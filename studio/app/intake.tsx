import { useEffect, useRef, useState } from "react";
import type { Question } from "../src/grilling";

export default function Intake({
  questions,
  disabled,
  submit,
}: {
  questions: Question[];
  disabled: boolean;
  submit: (answer: string) => void;
}) {
  const form = useRef<HTMLFormElement>(null);
  const [answers, setAnswers] = useState<Record<number, string>>({});
  const [custom, setCustom] = useState<Record<number, string>>({});
  useEffect(() => {
    // Let the transcript finish its initial resize and follow-to-bottom first.
    let frame = requestAnimationFrame(() => {
      frame = requestAnimationFrame(() => {
        form.current?.scrollIntoView({ block: "start" });
      });
    });
    return () => cancelAnimationFrame(frame);
  }, []);
  // Empty string selects the custom field; undefined means unanswered.
  const values = questions.map((_, i) =>
    answers[i] === "" ? custom[i]?.trim() : answers[i],
  );
  const count = values.filter(Boolean).length;
  const complete = count === questions.length;
  return (
    <form
      ref={form}
      className="intake"
      aria-label="Creature design choices"
      onSubmit={(e) => {
        e.preventDefault();
        if (complete && !disabled)
          submit(values.map((value, i) => `Q${i + 1}: ${value}`).join("\n"));
      }}
    >
      <div className="row">
        <strong>Design choices</strong>
        <i />
        <small aria-live="polite">
          {count} of {questions.length} answered
        </small>
      </div>
      <button
        type="button"
        className="chip"
        disabled={
          disabled || questions.every((_, i) => answers[i] !== undefined)
        }
        onClick={() =>
          setAnswers(questions.map((q, i) => answers[i] ?? q.recommendation))
        }
      >
        Use suggestions for remaining
      </button>
      {questions.map(({ question, recommendation, alternatives }, i) => {
        const choices = new Set([
          recommendation,
          ...(alternatives?.length
            ? alternatives
            : ["No, suggest another option"]),
          "",
        ]);
        return (
          <fieldset key={i} disabled={disabled}>
            <legend>
              {i + 1}. {question}
            </legend>
            {[...choices].map((choice) => (
              <label key={choice}>
                <input
                  type="radio"
                  name={`choice-${i}`}
                  checked={answers[i] === choice}
                  onChange={() => setAnswers({ ...answers, [i]: choice })}
                />
                <span>
                  {choice === recommendation && <strong>Recommended</strong>}
                  {choice || "Custom answer"}
                </span>
              </label>
            ))}
            {answers[i] === "" && (
              <input
                autoFocus
                aria-label={`Custom answer for ${question}`}
                placeholder="Your answer"
                maxLength={600}
                value={custom[i] ?? ""}
                onChange={(e) => setCustom({ ...custom, [i]: e.target.value })}
              />
            )}
          </fieldset>
        );
      })}
      <div className="intake-actions">
        <button className="primary" disabled={disabled || !complete}>
          Submit answers
        </button>
      </div>
    </form>
  );
}
