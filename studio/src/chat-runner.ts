import {
  generateReply,
  blankCreature,
  options,
  ranges,
  dimensions,
  animationPrompt,
} from "./model";
import { generateInterview, grilling } from "./grilling";
import type { Thread, Turn } from "./chat";
import type { SharedPack } from "./packs";
import { lines } from "./plan-stream";
import { POST as provider } from "../app/api/generate/route";
import { finish, progress } from "./chat-store";

const partRules = `Cuboid centers at absolute [x,y,z], +Y up +Z forward, feet y=0, 16px/block before uniform scale. 1-48 parts parent before child, one null root. Unique IDs ASCII lowercase snake_case <=31 starting with letter. at -48..48, size integer 1..24, motion fixed/head/leg/tail/wing, color index 0-5, six #rrggbb colors. Optional collar:true marks a separate cuboid as a dyeable collar: invisible until tamed, red by default. Preserve existing collar flags on unrelated edits.`;

export async function run(
  thread: Thread,
  pack: SharedPack,
  creatureId: string,
  model: string,
) {
  const { turns, job } = thread,
    confirmPlan = job.generate,
    revision = job.revision,
    list = pack.creatures,
    c = list.find((x) => x.id === creatureId) ?? blankCreature(),
    dims = dimensions(c),
    previous = turns.at(-2),
    form = list.length
      ? (previous?.proposal?.modelForm ?? "shared")
      : undefined,
    interviewed = !!previous?.kind && previous.revision === revision;
  const messages = [
    {
      role: "system",
      content: !confirmPlan
        ? `${grilling}
${interviewed ? "Continue the current interview." : "Start a fresh interview. Propose a plan immediately if the direction is clear."}
${list.length ? `Editing ${JSON.stringify(c)}. Selected preview: ${turns.at(-1)?.previewForm ?? "adult"}. Dimensions: ${JSON.stringify(dims)}` : "Creating the first creature in an empty pack."}
Choices: ${JSON.stringify(options)}. Bounds: ${JSON.stringify(ranges)}. These are base creature settings; use the feature catalog for engine and animation choices.`
        : form && form !== "shared"
          ? `Apply only the latest confirmed ${form} geometry edit to this one creature. Reply ONLY JSON with a short "message" (1-600 characters) and ${form === "adult" ? '"parts" (adult only)' : form === "baby" ? '"babyParts" (baby only)' : 'both "parts" (adult) and "babyParts" (baby)'}. No other fields or creature wrapper. Each field is the complete updated part array including unchanged parts. Start babyParts from the current babyParts or, if absent, the original adult parts. Studio applies 55% baby scale and automatically switches to the adult at maturity. Do not bake in this scale. Preserve unrelated parts, IDs and animation bindings. ${partRules} Current state (overrides prior turns): ${JSON.stringify(c)}`
          : `Apply only the latest confirmed plan. Choose sensible implementation details such as jump timing unless specified. Keep unrequested behaviors off on new creatures, including wander and followOwner. Replace the single placeholder cube when designing a new creature. Exclude extension-only requests; describe partial results in message. ${list.length ? "Preserve all unrelated details. Omit babyParts; Studio keeps the current baby model." : "Create a new creature; the current state is only a schema example. For distinct looks by age, include both parts and babyParts in creature."} Design a Minecraft creature. For regular edits reply ONLY JSON {"message":"brief changes","creature":full updated object}. Keep the exact fields. Message 1-600 characters. Creature name 1-36 letters (including Chinese), digits, spaces, underscores, apostrophes or hyphens. Clip names 1-32 characters. ${partRules} Optional scale 0.005..128, default 1. Width and height are BASE collision only, scaled automatically. For new creatures set scale = requested height in blocks / unscaled model height in blocks. For resize-only edits reply ONLY {"message":"brief change","resize":{"height":60}} with exactly one of height, width, length (absolute blocks) or factor (relative multiplier). Current model dimensions in blocks: ${JSON.stringify(dims)}. Player height 1.8, iron golem 2.7. Aim for at most 40 parts; count before replying. For tall designs keep every center within bounds by using smaller base geometry and uniform scale. Choices ${JSON.stringify(options)}, bounds ${JSON.stringify(ranges)}. Health integer. ${animationPrompt} Current state (overrides prior turns): ${JSON.stringify(c)}`,
    },
    ...turns.map((t) => ({
      role: t.role,
      content: t.images?.length
        ? [
            { type: "text", text: t.text },
            ...t.images.map((url) => ({
              type: "image_url",
              image_url: { url },
            })),
          ]
        : t.text,
    })),
  ];

  let failure =
    "Invalid provider reply. Your last version is safe. Revise or retry.";
  async function complete(correction?: { text: string; feedback: string }) {
    if (correction) progress(job.id, "Correcting provider reply…");
    const conversation = correction
      ? [
          ...messages,
          { role: "assistant", content: correction.text },
          { role: "user", content: correction.feedback },
        ]
      : messages;
    // A server-owned request: neither cancellation nor a save destination comes from the browser.
    const response = await provider(
      new Request("http://localhost/api/generate", {
        method: "POST",
        headers: {
          "content-type": "application/json",
          accept: confirmPlan ? "application/x-ndjson" : "application/json",
        },
        body: JSON.stringify({ messages: conversation, model }),
      }),
    );
    let text = "";
    for await (const line of lines(response.body!, 6e6)) {
      if (!line.trim()) continue;
      const e = JSON.parse(line);
      if (e.error) {
        failure =
          response.status === 404
            ? "Provider 404. Check model access and endpoint."
            : e.error;
        throw Error();
      }
      if (e.progress)
        progress(
          job.id,
          `Shaping ${e.progress.parts} parts · ${e.progress.characters} chars`,
        );
      if (typeof e.content === "string") text = e.content;
    }
    return text;
  }
  try {
    const result = confirmPlan
      ? await generateReply(c, complete, form)
      : await generateInterview(interviewed, complete, !!list.length);
    const turn: Turn = {
      role: "assistant",
      timestamp: Date.now(),
      ...("creature" in result
        ? { text: result.message }
        : { ...result, revision }),
    };
    failure = "Could not save the result. Retry when storage is available.";
    finish(
      thread,
      pack,
      creatureId,
      turn,
      "creature" in result ? result.creature : undefined,
    );
  } catch {
    progress(job.id, failure, true);
  }
}
