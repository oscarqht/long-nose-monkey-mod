import type { Question, Proposal } from "./grilling";
export type Turn = {
  timestamp: number;
  kind?: "questions" | "plan";
  blocked?: boolean;
  proposal?: Proposal;
  questions?: Question[];
  revision?: string | null;
  role: "user" | "assistant";
  text: string;
  images?: string[];
  previewForm?: "adult" | "baby";
  failures?: string[];
};
export type Thread = { id: string; version: number; turns: Turn[]; job: Job };
export type Job = {
  threadId: string;
  id: string;
  revision: string;
  generate: boolean;
  started: number;
  state: "running" | "done" | "failed" | "interrupted";
  progress: string;
  result?: { packId: string; creatureId: string; revision: string };
};
export type History = {
  threads: { id: string; title: string; state: string }[];
  thread?: Thread;
};
