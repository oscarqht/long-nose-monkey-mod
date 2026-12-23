import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { PHASE_DEVELOPMENT_SERVER, PHASE_PRODUCTION_BUILD } from "next/constants.js";

// Build once per Next build/dev launch, never at request time or on next start.
export default function config(phase) {
  if (![PHASE_PRODUCTION_BUILD, PHASE_DEVELOPMENT_SERVER].includes(phase)) return {};
  const args = ["-p", "../paper-plugin", "jar"];
  if (process.env.GRADLE_OFFLINE === "1") args.push("--offline");
  execFileSync("../gradlew", args, { stdio: "inherit" });
  const version = readFileSync("../paper-plugin/gradle.properties", "utf8").match(/^version=(\S+)$/m)[1];
  const jar = readFileSync(`../paper-plugin/build/libs/long-nose-monkey-paper-${version}.jar`);
  const hash = createHash("sha256").update(jar).digest("hex").slice(0, 16);
  const url = `/paper-loader/LongNoseMonkey-${version}-${hash}.jar`;
  mkdirSync("public/paper-loader", { recursive: true });
  writeFileSync(`public${url}`, jar);
  return { env: { NEXT_PUBLIC_PAPER_LOADER: url } };
}
