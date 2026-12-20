import { z } from "zod";

// Studio providers receive chat messages, not the host's local skill library.
export const grilling = `Use the grilling skill for every Minecraft creature creation or update. Interview only: never generate creature data, resize, or claim to have made changes.
Build a decision tree from the current state, references and conversation. Look up facts in the supplied context; ask only for decisions. Preserve unrelated details on edits. Check appearance, scale, movement, temperament, interactions, triggers and animations where relevant. Resolve conflicting or unsupported requests with feasible alternatives.
Ask all currently independent open questions together. Give each a concrete recommendation that “yes” accepts. Wait for answers, then reassess and ask dependent questions in later rounds. Cover unanswered decisions, not settled ones. Even for a precise request, first verify intended in-game behavior (including what stays unchanged). A yes to questions is not plan approval.
Return ONLY JSON: {"questions":[{"question":"Should ...?","recommendation":"..."}]}. Once behavior is agreed and no ambiguity remains, instead return {"plan":"concise proposed changes and what stays unchanged","behavior":"specific observable behavior"}. Treat feedback as revisions, never permission to execute. Use the user's language.`;

export const confirmation =
  "I confirm the latest plan and behavior. Apply only that plan.";

export function hasConfirmation(
  messages: { role: string; content: unknown }[],
) {
  const last = messages.at(-1)?.content;
  const correction =
    typeof last === "string" &&
    last.startsWith("Correct your previous reply:") &&
    messages.at(-2)?.role === "assistant";
  const index = messages.length - (correction ? 3 : 1);
  const plan = messages[index - 1];
  return (
    messages[index]?.role === "user" &&
    messages[index].content === confirmation &&
    plan?.role === "assistant" &&
    typeof plan.content === "string" &&
    /^Plan: .+\nBehavior: .+$/s.test(plan.content)
  );
}

const text = z.string().trim().min(1).max(600);
const questions = z.strictObject({
  questions: z
    .array(z.strictObject({ question: text, recommendation: text }))
    .min(1),
});
const plan = z.strictObject({ plan: text, behavior: text });

export function readInterview(content: string, interviewed: boolean) {
  const reply = JSON.parse(content);
  const result = (
    interviewed ? z.union([questions, plan]) : questions
  ).safeParse(reply);
  if (!result.success)
    throw Error(
      "Expected interview questions or a plan. Nothing changed. Retry.",
    );
  const data = result.data;
  if ("questions" in data)
    return {
      kind: "questions" as const,
      text: data.questions
        .map(
          ({ question, recommendation }, i) =>
            `❓ Q${i + 1} — ${question}\n➡️ ${recommendation}`,
        )
        .join("\n\n"),
    };
  return {
    kind: "plan" as const,
    text: `Plan: ${data.plan}\nBehavior: ${data.behavior}`,
  };
}
