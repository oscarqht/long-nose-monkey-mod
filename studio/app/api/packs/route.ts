import { access } from "../../../src/pack-store";
import { changes } from "../../../src/packs";

export function GET() {
  return access();
}
export async function POST(request: Request) {
  if (request.headers.get("content-type")?.split(";")[0] !== "application/json")
    return new Response(null, { status: 415 });
  const parsed = changes.safeParse(await request.json().catch(() => null));
  return parsed.success
    ? access(parsed.data)
    : Response.json({ error: "Invalid pack changes." }, { status: 400 });
}
