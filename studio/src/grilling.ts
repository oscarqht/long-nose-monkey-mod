import {
  assessment,
  capabilityCatalog,
  feature,
  needsExtension,
} from "./capabilities";
import { z } from "zod";

// Studio providers receive chat messages, not the host's local skill library.
export const grilling = `Use the grilling skill for every Minecraft creature creation or update. Interview only: never generate creature data, resize, or claim to have made changes.
Ask at most three short questions together, only about unresolved creative direction or signature in-game behaviors that materially change the user's idea. Prefer one round. If the request is clear, including a conversational adjustment, return a plan immediately. Preserve unrelated details on edits. A new creature starts blank: do not suggest or ask to retain unrequested mechanics, interactions, loot or natural spawning. Never run through a checklist.
Choose sensible minor details yourself, including jump timing, cooldowns, distances, stats and animation keyframes. Honor explicit values and later chat adjustments. Ask again only for a material conflict or unsupported request needing an alternative. Give a concrete recommendation and 1–3 distinct alternatives per question; the form provides custom answers. Answers are not plan approval.
Return ONLY JSON: {"questions":[{"question":"How should it move?","recommendation":"Walk with a waddle","alternatives":["Hop","Run on all fours"]}]}. When the creative direction is clear, instead return {"plan":"concise proposed changes and what stays unchanged","behavior":"specific observable behavior","features":[{"id":"treeSeeking","request":"Rest in the canopy"}]}. List each requested capability with an exact catalog ID and short request description. When a specific platform was requested, add target (Fabric, Paper including Geyser, or Bedrock for standalone) to each feature; otherwise omit target. Explain any limitations in behavior and include only feasible agreed changes in plan. Ask about alternatives before substituting anything. Treat feedback as revisions, never permission to execute. Use the user's language.
When editing an existing creature, every appearance plan must also include top-level modelForm. Use "adult" or "baby" for edits to that form's geometry only, "both" only when changing both models, or "shared" for ordinary whole-creature edits such as a palette change. Explicit age instructions override the preview; for local part edits without an age use the selected preview. A form to KEEP is not a target. Example: "make adult eyes small horizontal rectangles, keep big baby eyes" means modelForm:"adult" even without babyParts; Studio preserves the original baby automatically. Propose this directly. Omit modelForm for new creatures and non-appearance plans.
Use exactly one of those JSON objects with no extra fields or markdown. All strings must be nonempty. Each question, recommendation, alternative, plan and behavior is at most 600 characters. Include 1–24 features per plan; each request is at most 120 characters. The only target strings are "Fabric", "Paper", "Bedrock".
${capabilityCatalog}`;

export const confirmation =
  "I confirm the latest plan and behavior. Apply only that plan.";

export function hasConfirmation(
  messages: { role: string; content: unknown }[],
  proposal: unknown,
  editing = false,
) {
  const last = messages.at(-1)?.content;
  const correction =
    messages.at(-1)?.role === "user" &&
    typeof last === "string" &&
    last.startsWith("Correct your previous reply:") &&
    messages.at(-2)?.role === "assistant";
  const index = messages.length - (correction ? 3 : 1);
  // Recompute the displayed assessment; never accept a status flag or plan-shaped text on its own.
  const parsed = plan.safeParse(proposal);
  if (!parsed.success || (editing && missingModelForm(parsed.data)))
    return false;
  const review = reviewPlan(parsed.data);
  const previous = messages[index - 1];
  return (
    messages[index]?.role === "user" &&
    messages[index].content === confirmation &&
    previous?.role === "assistant" &&
    !review.blocked &&
    previous.content === review.text
  );
}

const text = z.string().trim().min(1).max(600);
const question = z.strictObject({
  question: text,
  recommendation: text,
  alternatives: z.array(text).max(3).optional(),
});
export type Question = z.infer<typeof question>;
const questions = z.strictObject({
  questions: z.array(question).min(1).max(3),
});
const plan = z.strictObject({
  plan: text,
  behavior: text,
  features: z.array(feature).min(1).max(24),
  modelForm: z.enum(["adult", "baby", "both", "shared"]).optional(),
});

export function readInterview(content: string, _interviewed: boolean) {
  let reply;
  try {
    reply = JSON.parse(content);
  } catch {
    throw Error("Invalid interview JSON.");
  }
  // Validate the intended shape directly so corrections name the failing field.
  const result = (
    reply && typeof reply === "object" && !("questions" in reply)
      ? plan
      : questions
  ).safeParse(reply);
  if (!result.success) {
    const issues = result.error.issues
      .slice(0, 3)
      .map(
        (issue) =>
          `${issue.path.join(".") || "reply"}: ${issue.code === "unrecognized_keys" ? "unexpected fields" : issue.message}`,
      );
    throw Error(`Invalid interview response: ${issues.join("; ")}`);
  }
  const data = result.data;
  if ("questions" in data)
    return {
      kind: "questions" as const,
      questions: data.questions,
      text: data.questions
        .map(
          ({ question, recommendation }, i) =>
            `❓ Q${i + 1} — ${question}\n➡️ ${recommendation}`,
        )
        .join("\n\n"),
    };
  return reviewPlan(data);
}

export type Proposal = z.infer<typeof plan>;
// Older shared chats may contain an appearance plan made before form selection.
export function missingModelForm(proposal: Proposal) {
  return (
    !proposal.modelForm &&
    proposal.features.some(({ id }) => id === "appearance")
  );
}
const formLabels = {
  adult: "Adult only · keep baby unchanged",
  baby: "Baby only · keep adult unchanged",
  both: "Adult and baby",
  shared: "Whole creature · preserve custom baby parts",
};
function reviewPlan(data: Proposal) {
  const blocked = data.features.every(needsExtension);
  return {
    kind: "plan" as const,
    proposal: data,
    blocked,
    text: `${blocked ? "Engine extension required" : "Plan"}: ${data.plan}\nBehavior: ${data.behavior}\n${data.modelForm ? `Model: ${formLabels[data.modelForm]}\n` : ""}${data.features
      .map((item) => `• ${item.request}: ${assessment(item)}`)
      .join("\n")}`,
  };
}

export async function generateInterview(
  interviewed: boolean,
  request: (correction?: { text: string; feedback: string }) => Promise<string>,
  editing = false,
) {
  function review(content: string) {
    const result = readInterview(content, interviewed);
    if (editing && result.kind === "plan" && missingModelForm(result.proposal))
      throw Error(
        "Specify modelForm: adult, baby, both or shared for this appearance edit.",
      );
    return result;
  }
  const text = await request();
  try {
    return review(text);
  } catch (error) {
    const shape =
      "up to three creative questions or a plan with behavior and features";
    const corrected = await request({
      text: text.slice(0, 16000),
      feedback: `Correct your previous interview reply: ${error instanceof Error ? error.message : "Invalid JSON"}. Preserve the user's answers. Return only JSON for ${shape} using the exact system format.`,
    });
    return review(corrected);
  }
}
