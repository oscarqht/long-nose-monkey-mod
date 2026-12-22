import {
  accept,
  history,
  submission,
  ChatConflict,
} from "../../../src/chat-store";
import { run } from "../../../src/chat-runner";
import { ZodError } from "zod";
function failure(e: unknown) {
  if (e instanceof ChatConflict)
    return Response.json({ error: e.message }, { status: 409 });
  if (e instanceof SyntaxError || e instanceof ZodError)
    return Response.json(
      { error: "Check request, text and image limits." },
      { status: 400 },
    );
  return Response.json({ error: "Chat storage unavailable." }, { status: 503 });
}
export function GET(request: Request) {
  try {
    return Response.json(history(new URL(request.url).searchParams), {
      headers: { "Cache-Control": "no-store" },
    });
  } catch (e) {
    return failure(e);
  }
}
export async function POST(request: Request) {
  const origin = request.headers.get("origin");
  if (origin && URL.parse(origin)?.host !== request.headers.get("host"))
    return new Response(null, { status: 403 });
  if (
    !request.body ||
    request.headers.get("content-type")?.split(";")[0] !== "application/json"
  )
    return new Response(null, { status: 415 });
  try {
    const chunks: Uint8Array[] = [];
    let size = 0;
    for await (const chunk of request.body) {
      size += chunk.length;
      if (size > 24 * 1024 * 1024)
        return Response.json({ error: "Use smaller images." }, { status: 413 });
      chunks.push(chunk);
    }
    const input = submission.parse(
      JSON.parse(Buffer.concat(chunks).toString()),
    );
    const { thread, pack } = accept(input);
    void run(thread, pack, input.creatureId, input.model).catch(() =>
      console.error("Studio job storage unavailable."),
    );
    return Response.json(thread, { status: 202 });
  } catch (e) {
    return failure(e);
  }
}
