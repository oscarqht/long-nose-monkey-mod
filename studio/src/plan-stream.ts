export const providerTimeout = 240_000;

export interface Activity {
  characters: number;
  parts: number;
}
export function activity(content: string): Activity {
  return {
    characters: content.length,
    parts: content.match(/"motion"\s*:/g)?.length ?? 0,
  };
}

// A network chunk can end inside a UTF-8 character or an event line.
export async function* lines(source: AsyncIterable<Uint8Array>, limit: number) {
  let pending = "",
    bytes = 0;
  const decoder = new TextDecoder();
  for await (const chunk of source) {
    bytes += chunk.byteLength;
    if (bytes > limit) throw Error("Response too large. Try a smaller build.");
    const parts = (pending + decoder.decode(chunk, { stream: true })).split(
      "\n",
    );
    pending = parts.pop()!;
    yield* parts;
  }
  pending += decoder.decode();
  if (pending) yield pending;
}

export async function readPlan(
  source: AsyncIterable<Uint8Array>,
  update: (info: Activity) => void,
) {
  let content = "",
    finished = false,
    last = -Infinity;
  for await (const line of lines(source, 4 * 1024 * 1024)) {
    if (!line.startsWith("data:")) continue;
    const data = line.slice(5).trim();
    if (!data) continue;
    if (data === "[DONE]") {
      finished = true;
      break;
    }
    const event = JSON.parse(data);
    if (event.error) throw Error("Provider interrupted the build. Retry.");
    const choice = event.choices?.[0];
    if (choice?.finish_reason === "length")
      throw Error("Plan truncated. Try a smaller build.");
    if (choice?.finish_reason === "stop") finished = true;
    const text = choice?.delta?.content;
    if (typeof text !== "string" || !text) continue;
    content += text;
    if (performance.now() - last >= 250) {
      update(activity(content));
      last = performance.now();
    }
  }
  if (!finished || !content)
    throw Error("Incomplete provider response. Retry.");
  return content;
}
