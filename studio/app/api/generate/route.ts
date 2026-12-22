import { randomUUID } from "node:crypto";
import { z } from "zod";
import { access } from "../../../src/pack-store";
import { sharedPack, type Snapshot } from "../../../src/packs";
import {
  hasConfirmation,
  missingModelForm,
  type Proposal,
} from "../../../src/grilling";
import { parseReply, blankCreature } from "../../../src/model";
import { providerTimeout, readPlan } from "../../../src/plan-stream";
import { lookup } from "node:dns/promises";
import http from "node:http";
import https from "node:https";
import ipaddr from "ipaddr.js";
import { completionURL } from "../../../src/endpoint";

const destination = z.strictObject({
  packId: z.uuid(),
  revision: z.uuid(),
  creatureId: z.string().regex(/^[a-z][a-z0-9_]{0,30}$/),
});

// Read before contacting the provider; never hold a database lock during generation.
async function prepareSave(input: unknown, proposal: Proposal) {
  const { packId, revision, creatureId } = destination.parse(input);
  const response = access();
  if (!response.ok)
    return error(503, "Pack storage unavailable. Generation not started.");
  const snapshot: Snapshot = await response.json();
  const pack = snapshot.packs.find((p) => p.id === packId);
  const selected = pack?.creatures.find((c) => c.id === creatureId);
  if (
    !pack ||
    snapshot.revisions[packId] !== revision ||
    (pack.creatures.length && !selected)
  )
    return error(409, "Pack changed. Reload before generating.");

  if (selected && missingModelForm(proposal))
    return error(400, "Review a new plan specifying which model to edit.");

  return async (content: string) => {
    let generated;
    try {
      generated = {
        ...parseReply(
          content,
          selected ?? blankCreature(),
          selected ? (proposal.modelForm ?? "shared") : undefined,
        ).creature,
        id: creatureId,
      };
    } catch {
      // Let the existing validation/correction flow request a corrected reply.
      return { content };
    }
    let value = sharedPack.parse({
      ...pack,
      creatures: selected
        ? pack.creatures.map((c) => (c.id === creatureId ? generated : c))
        : [generated],
    });
    let write = access([{ id: packId, revision, value }]);
    if (write.status === 409) {
      // Another editor won the revision race. Keep their changes and our result.
      value = {
        id: randomUUID(),
        name: pack.name.slice(0, 52) + " (recovered)",
        creatures: [generated],
      };
      write = access([{ id: value.id, revision: null, value }]);
    }
    if (!write.ok) return { content }; // Browser retains a retryable draft.
    const { revisions }: Snapshot = await write.json();
    return {
      content,
      saved: { value, revision: revisions[value.id], creatureId },
    };
  };
}

export const runtime = "nodejs";
const headers = { "Cache-Control": "no-store" };
const error = (status: number, message: string) =>
  Response.json({ error: message }, { status, headers });
class TooLarge extends Error {}

async function readJSON(stream: AsyncIterable<Uint8Array>, limit: number) {
  const chunks: Uint8Array[] = [];
  let size = 0;
  for await (const chunk of stream) {
    size += chunk.byteLength;
    if (size > limit) throw new TooLarge();
    chunks.push(chunk);
  }
  return JSON.parse(Buffer.concat(chunks).toString("utf8"));
}

const hints: Record<number, string> = {
  400: "Check image, model and high reasoning support or shorten the conversation.",
  401: "Check the API key.",
  403: "Check key permissions.",
  413: "Use smaller images.",
  429: "Check quota or wait before retrying.",
};

function modelIDs(host: string) {
  const plain = "gpt-6.3-astra";
  const qualified = `openai::${plain}`;
  if (host === "api.openai.com")
    return [process.env.VOXELUME_OPENAI_MODEL || plain];
  const override =
    host === "ai.alpha.insea.io"
      ? process.env.VOXELUME_ALPHA_MODEL
      : process.env.VOXELUME_CUSTOM_MODEL;
  return override ? [override] : [plain, qualified];
}

// Classify without echoing upstream text, which may include credentials or user input.
async function notFoundKind(response: http.IncomingMessage) {
  const body = await readJSON(response, 65536).catch(() => null);
  const detail = body?.error ?? body;
  const description =
    typeof detail === "string"
      ? detail
      : `${detail?.code} ${detail?.message} ${detail?.param}`;
  if (/model|deployment/i.test(description)) return "model";
  if (/route|endpoint|path|unknown url/i.test(description)) return "route";
  return "unknown";
}

export async function POST(request: Request) {
  const origin = request.headers.get("origin");
  if (origin && URL.parse(origin)?.host !== request.headers.get("host"))
    return error(403, "Use the same origin as the Creature Studio server.");
  if (
    !request.body ||
    request.headers.get("content-type")?.split(";")[0] !== "application/json"
  )
    return error(415, "Expected JSON.");

  const endpoint = process.env.VOXELUME_API_ENDPOINT?.trim();
  const key = process.env.VOXELUME_API_KEY?.trim();
  if (!endpoint || !key || /[\r\n]/.test(key))
    return error(
      503,
      "Set VOXELUME_API_ENDPOINT and VOXELUME_API_KEY on the server.",
    );
  let url: URL;
  try {
    url = new URL(completionURL(endpoint));
  } catch {
    return error(503, "Use HTTPS or local HTTP for VOXELUME_API_ENDPOINT.");
  }

  let override = "";
  let messages: unknown[];
  let save:
    Exclude<Awaited<ReturnType<typeof prepareSave>>, Response> | undefined;
  try {
    const input = await readJSON(request.body, 24 * 1024 * 1024);
    if (!Array.isArray(input?.messages) || !input.messages.length)
      return error(400, "Invalid conversation.");
    const last = input.messages.at(-1);
    const content = last?.content;
    const hasInput =
      typeof content === "string"
        ? content.trim()
        : Array.isArray(content) &&
          content.some(
            (part) =>
              (part?.type === "text" &&
                typeof part.text === "string" &&
                part.text.trim()) ||
              (part?.type === "image_url" &&
                typeof part.image_url?.url === "string" &&
                part.image_url.url.trim()),
          );
    if (last?.role !== "user" || !hasInput)
      return error(400, "Provide text or a reference image.");
    if (input.destination !== undefined) {
      if (!hasConfirmation(input.messages, input.proposal))
        return error(400, "Confirm the creature plan before generating.");
      const prepared = await prepareSave(input.destination, input.proposal);
      if (prepared instanceof Response) return prepared;
      save = prepared;
    }
    messages = input.messages;
    if (
      typeof input.model === "string" &&
      /^[\w.:/-]{1,100}$/.test(input.model)
    )
      override = input.model;
  } catch (e) {
    return e instanceof TooLarge
      ? error(413, hints[413])
      : error(400, "Invalid request format.");
  }

  const timeout = AbortSignal.timeout(providerTimeout);
  const signal = save ? timeout : AbortSignal.any([request.signal, timeout]);
  try {
    const host = url.hostname.replace(/^\[|\]$/g, "");
    const address = await lookup(host);
    const privateEndpoint = process.env.VOXELUME_PRIVATE_ENDPOINT?.trim();
    const trusted =
      url.href === "https://ai.alpha.insea.io/openai/v1/chat/completions" ||
      (privateEndpoint && url.href === completionURL(privateEndpoint));
    if (
      !trusted &&
      (url.protocol !== "https:" ||
        ipaddr.process(address.address).range() !== "unicast")
    )
      return error(
        403,
        "Private providers must be explicitly configured on the Creature Studio server.",
      );

    // Pin the checked address while preserving the original Host and TLS certificate checks.
    // Native requests do not follow redirects or forward any incoming browser headers.
    const transport = url.protocol === "https:" ? https : http;
    const streaming = request.headers.get("accept") === "application/x-ndjson";
    const send = (model: string, stream = streaming) =>
      new Promise<http.IncomingMessage>((resolve, reject) => {
        const req = transport.request(
          url,
          {
            method: "POST",
            agent: false,
            signal,
            family: address.family,
            lookup: (_, __, done) =>
              done(null, address.address, address.family),
            headers: {
              "Content-Type": "application/json",
              Authorization: `Bearer ${key}`,
            },
          },
          resolve,
        );
        req.on("error", reject);
        req.end(
          JSON.stringify({
            model,
            reasoning_effort: "high",
            messages,
            stream,
          }),
        );
      });
    const [primary, alternate] = override ? [override] : modelIDs(url.hostname);
    const attempted = [primary];
    let upstream = await send(primary);
    if (upstream.statusCode === 404) {
      let kind = await notFoundKind(upstream);
      if (alternate && kind !== "route" && !signal.aborted) {
        attempted.push(alternate);
        upstream = await send(alternate);
        if (upstream.statusCode === 404) kind = await notFoundKind(upstream);
      }
      if (upstream.statusCode === 404) {
        const hint =
          kind === "model"
            ? "Model not found or unavailable to this key. Check the provider’s model ID and access."
            : kind === "route"
              ? "Chat Completions route not found. Check the base URL and API version."
              : "Check the Chat Completions base URL and model access.";
        return error(
          404,
          `Provider 404 (${url.hostname}, ${attempted.join(", ")}). ${hint}`,
        );
      }
    }
    // Retry only an explicit rejection of streaming, never an interrupted completion.
    if (streaming && [400, 422].includes(upstream.statusCode ?? 0)) {
      const rejection = await readJSON(upstream, 65536).catch(() => null);
      const detail = rejection?.error ?? rejection;
      if (
        detail?.param === "stream" ||
        /\bstream(?:ing)?\b/i.test(detail?.message ?? "")
      )
        upstream = await send(attempted.at(-1)!, false);
    }
    const status = upstream.statusCode ?? 502;
    if (status !== 200) {
      upstream.destroy();
      if (status >= 300 && status < 400)
        return error(502, "Provider redirected. Enter the final API endpoint.");
      return error(
        status >= 400 && status <= 599 ? status : 502,
        `Provider ${status}. ${hints[status] ?? "Retry or check the provider."}`,
      );
    }
    if (upstream.headers["content-type"]?.includes("text/event-stream")) {
      const encoder = new TextEncoder();
      let cancelled = false;
      const body = new ReadableStream({
        async start(controller) {
          const emit = (event: object) => {
            if (!cancelled)
              controller.enqueue(encoder.encode(JSON.stringify(event) + "\n"));
          };
          try {
            emit({ connected: true });
            const content = await readPlan(upstream, (progress) =>
              emit({ progress }),
            );
            emit(save ? await save(content) : { content });
          } catch {
            emit({
              error: timeout.aborted
                ? "Provider timed out. Try a simpler creature."
                : "Incomplete provider stream. Retry or try a simpler creature.",
            });
          } finally {
            if (!cancelled) controller.close();
          }
        },
        cancel() {
          cancelled = true;
          if (!save) upstream.destroy();
        },
      });
      return new Response(body, {
        headers: {
          ...headers,
          "Content-Type": "application/x-ndjson",
          "X-Accel-Buffering": "no",
          "Content-Encoding": "identity",
        },
      });
    }
    const content = (await readJSON(upstream, 4 * 1024 * 1024))?.choices?.[0]
      ?.message?.content;
    if (typeof content !== "string")
      return error(502, "Expected a Chat Completions response.");
    return Response.json(save ? await save(content) : { content }, { headers });
  } catch (e) {
    if (timeout.aborted)
      return error(504, "Provider timed out. Try a simpler creature.");
    if (e instanceof TooLarge)
      return error(502, "Provider response too large. Try a simpler creature.");
    if (e instanceof SyntaxError)
      return error(
        502,
        "Provider returned invalid JSON. Check the Chat Completions endpoint.",
      );
    return error(
      502,
      "Creature Studio could not reach the provider. Check the endpoint and server network.",
    );
  }
}
