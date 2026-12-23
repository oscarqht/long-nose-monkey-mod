import { tmpdir } from "node:os";
import { chromium } from "playwright";
import { createServer } from "node:http";
import { spawn } from "node:child_process";
import { setTimeout as pause } from "node:timers/promises";
import assert from "node:assert/strict";
import { sample } from "./src/model";
import { unzipSync, strFromU8 } from "fflate";
import { mkdtempSync, readFileSync } from "node:fs";
async function run() {
  let calls = 0,
    streamed = false,
    rejected = false,
    context = false,
    image = false;
  const host = "127.0.0.1",
    url = "http://127.0.0.1:34982",
    endpoint = "http://127.0.0.1:34983/v1";
  const reopenDir = process.env.STUDIO_REOPEN;
  const gate = Promise.withResolvers<void>();
  const fixture = createServer(async (req, res) => {
    assert.equal(req.url, "/v1/chat/completions");
    assert.ok(req.headers.authorization === "Bearer fixture-only");
    let raw = "";
    for await (const chunk of req) raw += chunk;
    const { model, messages, stream } = JSON.parse(raw);
    if (!model.includes("::")) {
      res.writeHead(404, { "content-type": "application/json" });
      res.end(JSON.stringify({ error: { message: "model not found" } }));
      return;
    }
    if (reopenDir) {
      if (raw.includes("Try blue wings")) {
        res.writeHead(429);
        res.end("private upstream details");
        return;
      }
      const interview = messages[0].content.includes("grilling skill");
      if (!interview) {
        calls++;
        await gate.promise;
      }
      const content = JSON.stringify(
        interview
          ? {
              plan: "Give Mosswing lilac wings",
              behavior: "Keep its steady flight.",
              features: [{ id: "flight", request: "Physical flight" }],
            }
          : {
              message: "Lilac wings are ready. Flight behavior is unchanged.",
              creature: { ...sample(), name: "Lilac Mosswing" },
            },
      );
      res.end(JSON.stringify({ choices: [{ message: { content } }] }));
      return;
    }
    if (messages[0].content.includes("grilling skill")) {
      const last = messages.at(-1).content;
      const answer = typeof last === "string" ? last : "";
      let reply: unknown = messages[0].content.includes(
        "Start a fresh interview",
      )
        ? {
            questions: [
              {
                question: "How should it fly?",
                recommendation: "Fly with steady wingbeats",
                alternatives: ["Glide between wingbeats", "Hover in place"],
              },
              {
                question: "How should it react to players?",
                recommendation: "Stay friendly",
                alternatives: ["Defend itself if attacked"],
              },
            ],
          }
        : calls === 0 && answer.startsWith("Q1:")
          ? {
              plan: "No changes",
              behavior: "Standalone Bedrock cannot carry offspring.",
              features: [
                {
                  id: "carryOffspring",
                  request: "Carry babies",
                  target: "Bedrock",
                },
              ],
            }
          : {
              plan: "Update Moonwing",
              behavior: "Flies with wingbeats",
              features: [{ id: "flight", request: "Physical flight" }],
            };
      if (!calls && answer.startsWith("Q1:") && !answer.includes("At dusk")) {
        reply = {
          plan: "Fly",
          behavior: "x".repeat(601),
          features: [{ id: "flight", request: "Fly" }],
        };
      } else if (
        !calls &&
        answer.startsWith("Correct your previous interview reply:")
      ) {
        assert.match(messages.at(-1).content, /behavior/);
        assert.match(messages.at(-3).content, /Glide between wingbeats/);
        reply = {
          questions: [
            {
              question: "When should it fly?",
              recommendation: "At dusk",
              alternatives: ["At dawn"],
            },
          ],
        };
      }
      res.writeHead(200, { "content-type": "application/json" });
      res.end(
        JSON.stringify({
          choices: [{ message: { content: JSON.stringify(reply) } }],
        }),
      );
      return;
    }
    const c = sample(2);
    c.name = "Moonwing";
    c.colors[0] = "#b19ae8";
    if (calls === 1 && stream) {
      rejected = true;
      res.writeHead(400, { "content-type": "application/json" });
      res.end(JSON.stringify({ error: { param: "stream" } }));
      return;
    }
    calls++;
    if (calls === 1) image = raw.split("data:image/png").length === 3;
    if (calls >= 2) {
      context =
        context ||
        (messages.length > 7 && messages[0].content.includes("Moonwing"));
      c.colors[3] = "#ffb533";
      c.tame = "carrot";
      c.parts
        .filter((p) => p.motion === "wing")
        .forEach((p) => (p.size[0] = 16));
    }
    // Fail both the initial reply and its automatic correction to test manual retry.
    const content =
      calls === 4 || calls === 5
        ? "invalid"
        : calls === 3
          ? JSON.stringify({
              message:
                "Added a looping tilt, seated bow, attack snap and fright jump.",
              engine: {
                events: [
                  { on: "custom_fright", actions: [{ type: "hop", delay: 4 }] },
                ],
              },
              animations: [
                {
                  name: "Curious tilt",
                  trigger: "idle",
                  seconds: 2,
                  tracks: [
                    {
                      part: "head",
                      frames: [
                        [0, 0, 30],
                        [0, 0, -30],
                      ],
                    },
                  ],
                },
                {
                  name: "Bow",
                  trigger: "sit",
                  seconds: 1,
                  tracks: [{ part: "head", frames: [[35, 0, 0]] }],
                },
                {
                  name: "Startled",
                  trigger: "custom_fright",
                  seconds: 0.4,
                  tracks: [{ part: "head", frames: [[-20, 0, 0]] }],
                },
                {
                  name: "Snap",
                  trigger: "attack",
                  seconds: 1,
                  tracks: [
                    {
                      part: "head",
                      frames: [
                        [-20, 0, 0],
                        [30, 0, 0],
                      ],
                    },
                  ],
                },
              ],
            })
          : JSON.stringify({
              message:
                calls === 1
                  ? "Moonwing is ready with lilac scales and icy wings."
                  : "Widened the wings, added gold tips and changed taming to carrots.",
              creature: c,
            });
    if (calls === 1) {
      streamed = stream;
      res.writeHead(200, { "content-type": "text/event-stream" });
      for (let i = 0; i < content.length; i += 690) {
        res.write(
          "data: " +
            JSON.stringify({
              choices: [{ delta: { content: content.slice(i, i + 690) } }],
            }) +
            "\n\n",
        );
        await pause(400);
      }
      res.end("data: [DONE]\n\n");
    } else {
      await pause(650);
      res.setHeader("content-type", "application/json");
      res.end(JSON.stringify({ choices: [{ message: { content } }] }));
    }
  });
  const browser = await chromium.launch({
    executablePath: process.env.CHROMIUM,
    args: ["--enable-unsafe-swiftshader"],
  });
  await new Promise<void>((ok) => fixture.listen(34983, host, ok));
  const next = spawn(
    process.execPath,
    ["node_modules/next/dist/bin/next", "start", "-H", host, "-p", "34982"],
    {
      env: {
        ...process.env,
        STUDIO_DATA_DIR: mkdtempSync(tmpdir() + "/browser-packs-"),
        VOXELUME_PRIVATE_ENDPOINT: endpoint,
        VOXELUME_API_ENDPOINT: endpoint,
        VOXELUME_API_KEY: "fixture-only",
      },
      stdio: "inherit",
    },
  );
  try {
    for (let i = 0; i < 50; i++) {
      if (await fetch(url).catch(() => false)) break;
      await pause(200);
    }
    const babyDir = process.env.STUDIO_BABY_MODELS;
    if (babyDir) {
      const viewport = { width: 1440, height: 900 };
      const ctx = await browser.newContext({
        viewport,
        recordVideo: { dir: "../build/recordings", size: viewport },
      });
      const page = await ctx.newPage();
      const video = page.video()!;
      const click = (name: string) =>
        page.getByRole("button", { name, exact: true }).click();
      const form = page.getByRole("group", { name: "Model form" });
      const selectForm = (name: string) =>
        form.getByRole("button", { name, exact: true }).click();
      const part = page.getByLabel("Body part");
      const size = (axis: string) =>
        page
          .locator(".properties div")
          .filter({
            has: page.getByRole("heading", {
              name: "Size · pixels",
              exact: true,
            }),
          })
          .filter({
            has: page.getByRole("spinbutton", { name: axis, exact: true }),
          })
          .last()
          .getByRole("spinbutton", { name: axis, exact: true });
      const saved = () => page.getByText("Saved · Shared").waitFor();
      const shot = async (name: string) => {
        await page.locator(".scene canvas").waitFor();
        await pause(750);
        await page.screenshot({ path: `${babyDir}/${name}.png` });
      };
      async function change(axis: string, value: string) {
        await size(axis).fill(value);
        await size(axis).press("Tab");
        assert.equal(await size(axis).inputValue(), value);
      }
      try {
        await page.goto(url);
        await saved();
        await click("Parts");
        await part.selectOption("left_eye");
        assert.equal(await size("Y").inputValue(), "4");
        await shot("adult");
        await selectForm("Baby");
        await page.getByText("Default baby", { exact: false }).waitFor();
        await shot("default-baby");
        await click("Pack");
        const lineup = page.locator(".packView canvas");
        const defaultLineup = await lineup.screenshot();
        await click("Single");
        await click("Copy adult parts to baby");
        await change("X", "8");
        await change("Y", "7");
        await change("Z", "11");
        for (const eye of ["left_eye", "right_eye"]) {
          await part.selectOption(eye);
          await change("X", "5");
          await change("Y", "7");
        }
        await part.selectOption("left_eye");
        await shot("custom-baby");
        await selectForm("Adult");
        assert.equal(await size("X").inputValue(), "11");
        await part.selectOption("left_eye");
        assert.equal(await size("Y").inputValue(), "4");
        await click("Basics");
        const health = page.getByLabel("Health", { exact: true });
        await health.fill("29");
        await health.press("Tab");
        await saved();
        await page.reload();
        await saved();
        assert.equal(await health.inputValue(), "29");
        await click("Parts");
        await selectForm("Baby");
        assert.equal(await size("X").inputValue(), "8");
        await part.selectOption("left_eye");
        assert.equal(await size("Y").inputValue(), "7");
        await page.getByText("Custom baby model", { exact: false }).waitFor();
        await click("Pack");
        await page.getByText("Adult / baby height", { exact: true }).waitFor();
        assert.equal(await page.locator(".lineup button").count(), 3);
        assert.ok(!defaultLineup.equals(await lineup.screenshot()));
        await shot("pack-side-by-side");
        console.log(
          "PASS Pack view renders the reopened baby beside its adult",
        );
        console.log(
          "PASS adult and default baby, independent baby geometry, unrelated health edit, shared save and reopen",
        );
      } finally {
        await ctx.close();
        await video.saveAs(`${babyDir}/studio-flow.webm`);
      }
      return;
    }
    if (reopenDir) {
      const viewport = { width: 1440, height: 960 };
      const open = async (name: string) => {
        const context = await browser.newContext({
          viewport,
          recordVideo: { dir: "../build/recordings", size: viewport },
        });
        const page = await context.newPage();
        page.setDefaultTimeout(12000);
        await page.goto(url);
        await page.getByText("Saved · Shared").waitFor();
        const close = async () => {
          await context.close();
          await page.video()!.saveAs(`../build/${name}.webm`);
        };
        const shot = async (label: string) => {
          await pause(650);
          await page.screenshot({ path: `${reopenDir}/${label}.png` });
        };
        return {
          page,
          close,
          shot,
          prompt: page.getByRole("textbox", {
            name: "Describe your creature…",
          }),
        };
      };
      const first = await open("before");
      await first.page.getByText(/Anyone with pack access/).waitFor();
      await first.prompt.fill(
        "Give Mosswing lilac wings. Keep its flight unchanged.",
      );
      await first.shot("visibility");
      await first.prompt.press("Enter");
      await first.page.getByRole("button", { name: "Confirm plan" }).waitFor();
      assert.equal(calls, 0);
      await first.shot("plan");
      await first.page.getByRole("button", { name: "Confirm plan" }).click();
      await first.page.getByText(/Designing creature/).waitFor();
      await pause(850);
      await first.close();
      const other = await open("after");
      await other.page.getByText(/Designing creature/).waitFor();
      await other.shot("running");
      assert.equal(calls, 1);
      await pause(900);
      gate.resolve();
      await other.page
        .getByRole("heading", { name: "Lilac Mosswing" })
        .waitFor();
      await other.shot("result");
      const restore = Promise.withResolvers<void>();
      await other.page.route(
        "**/api/chats?*",
        async (route) => {
          await restore.promise;
          await route.continue();
        },
        { times: 1 },
      );
      const loading = other.page.getByText("Loading chat history…");
      try {
        await other.page.reload();
        await loading.waitFor();
        assert.equal(await other.page.getByText(/Let’s shape/).count(), 0);
        assert.ok(
          await other.page.getByLabel("Shared chat history").isDisabled(),
        );
        await other.shot("loading");
      } finally {
        restore.resolve();
      }
      await other.page.getByText(/Lilac wings are ready/).waitFor();
      assert.equal(await loading.count(), 0);
      await other.shot("history");
      const history = other.page.getByLabel("Shared chat history");
      const prior = await history.inputValue();
      assert.ok(prior);
      await other.page.getByTitle("New chat", { exact: true }).click();
      await other.page.getByText(/Let’s shape Lilac Mosswing/).waitFor();
      await other.prompt.fill("Try blue wings");
      await other.prompt.press("Enter");
      await other.page.getByText(/Provider 429/).waitFor();
      await other.page.reload();
      await other.page.getByText(/Provider 429/).waitFor();
      await other.shot("failure");
      assert.ok(
        !(await other.page.content()).includes("private upstream details"),
      );
      await history.selectOption(prior);
      await other.page.getByText(/Lilac wings are ready/).waitFor();
      assert.equal(calls, 1);
      await other.close();
      console.log(
        "PASS shared disclosure, confirmed generation, close first context, reconnect second context, saved result, fresh thread, safe persisted failure, reopen prior thread, one generation",
      );
      return;
    }
    const viewport = { width: 1440, height: 900 },
      ctx = await browser.newContext({
        viewport,
        recordVideo: { dir: "../build/recordings", size: viewport },
      }),
      page = await ctx.newPage(),
      video = page.video()!,
      issues: string[] = [];
    page.on("pageerror", (e) => {
      issues.push(e.message);
      console.error(e.message);
    });
    page.setDefaultTimeout(9000);
    const prompt = page.getByRole("textbox", {
      name: "Describe your creature…",
    });
    const transcript = page.getByRole("log", { name: "Conversation" });
    const shot = async (name: string) => {
        await pause(450);
        await page.screenshot({
          path: (process.env.STUDIO_SHOTS ?? "../outputs/") + name + ".png",
        });
      },
      title = (x: string) => page.getByTitle(x, { exact: true }).click(),
      click = (x: string) =>
        page.getByRole("button", { name: x, exact: true }).click(),
      send = async (text: string) => {
        await prompt.fill(text);
        await pause(480);
        const before = calls;
        await title("Send");
        const form = page.getByRole("form", {
          name: "Creature design choices",
        });
        await form.waitFor();
        await page.waitForFunction(() => {
          const log = document.querySelector('article [role="log"]');
          const first = log?.querySelector("legend");
          if (!log || !first) return false;
          const { top, bottom } = log.getBoundingClientRect();
          const question = first.getBoundingClientRect();
          return question.top >= top && question.bottom <= bottom;
        });
        const submit = form.getByRole("button", { name: "Submit answers" });
        assert.ok(await submit.isDisabled());
        assert.equal(await form.locator(":checked").count(), 0);
        assert.ok(await prompt.isHidden());
        const glide = form.getByLabel("Glide between wingbeats");
        await glide.check();
        await click("Use suggestions for remaining");
        assert.ok(await glide.isChecked());
        assert.ok(await submit.isEnabled());
        if (!before) await shot("intake");
        if (before === 1) {
          await form
            .getByLabel("Custom answer", { exact: true })
            .last()
            .check();
          assert.ok(await submit.isDisabled());
          await form
            .getByPlaceholder("Your answer")
            .fill("Follow friendly players");
        }
        await submit.click();
        if (!before) {
          await form.getByLabel("At dusk").check();
          assert.equal(calls, 0);
          await submit.click();
          await page
            .getByText(
              /Carry babies: Engine extension required on standalone Bedrock/,
            )
            .waitFor();
          assert.equal(
            await page.getByRole("button", { name: "Confirm plan" }).count(),
            0,
          );
          assert.equal(calls, 0);
          await prompt.fill("Just use physical flight instead");
          await prompt.press("Enter");
        }
        await page.getByRole("button", { name: "Confirm plan" }).waitFor();
        await page
          .getByText(/Physical flight: Supported on Fabric/)
          .last()
          .waitFor();
        assert.equal(
          await transcript
            .locator('[data-quotable-role="user"]')
            .last()
            .textContent(),
          !before
            ? "Just use physical flight instead"
            : `Q1: Glide between wingbeats\nQ2: ${before === 1 ? "Follow friendly players" : "Stay friendly"}`,
        );
        const confirm = page.getByRole("button", { name: "Confirm plan" });
        await prompt.fill("Not yet");
        assert.ok(await confirm.isDisabled());
        await prompt.fill("");
        assert.equal(calls, before);
        await click("Confirm plan");
      };
    const checkTheme = async (scheme: "light" | "dark") => {
      assert.equal(await page.getByTitle("Theme", { exact: true }).count(), 0);
      assert.equal(
        await page
          .locator("main")
          .evaluate((el) => getComputedStyle(el).backgroundColor),
        scheme === "dark" ? "rgb(21, 26, 32)" : "rgb(255, 255, 255)",
      );
    };
    await page.emulateMedia({ colorScheme: "light" });
    await page.goto(url);
    await page.waitForSelector("canvas");
    await checkTheme("light");
    await shot("light");
    const mode = page.locator('.viewMode [aria-pressed="true"]');
    assert.equal((await mode.innerText()).trim(), "Single");
    const selection = await page.locator(".info h1").innerText();
    await click("Pack");
    await page.waitForSelector(".packView canvas");
    assert.equal(await page.locator(".lineup button").count(), 3);
    assert.ok(await page.locator(".properties").isHidden());
    const shared = page.getByRole("group", { name: "Shared animations" });
    assert.deepEqual(await shared.locator("[aria-pressed]").allTextContents(), [
      "Idle",
      "Walk",
      "Fast walk",
      "Sit",
    ]);
    assert.ok(await shared.getByRole("button", { name: "Play" }).isVisible());
    assert.ok(await shared.locator(".age").isHidden());
    await shot("pack");
    const scene = page.locator(".scene canvas");
    await scene.hover();
    const framed = await scene.screenshot();
    await page.mouse.wheel(0, -400);
    assert.ok(!framed.equals(await scene.screenshot()));
    await title("Reset camera");
    await scene.hover(); // Exclude the reset button’s hover highlight.
    assert.ok(framed.equals(await scene.screenshot()));
    const rect = (await scene.boundingBox())!;
    const lineupFrame = () =>
      page.screenshot({
        clip: { ...rect, y: rect.y + rect.height / 4, height: rect.height / 2 },
      });
    await shared.getByRole("button", { name: "Walk", exact: true }).click();
    assert.equal(
      await shared.locator('[aria-pressed="true"]').innerText(),
      "Walk",
    );
    const walking = await lineupFrame();
    await pause(220);
    assert.ok(!walking.equals(await lineupFrame()));
    await shared.getByRole("button", { name: "Pause" }).click();
    await pause(150);
    const still = await lineupFrame();
    await pause(220);
    assert.ok(still.equals(await lineupFrame()));
    await shared.getByRole("button", { name: "Play" }).click();
    await pause(220);
    assert.ok(!still.equals(await lineupFrame()));
    await shot("pack-walk");
    await click("Single");
    assert.equal(
      await page.locator('.play [aria-pressed="true"]').innerText(),
      "Idle",
    );
    assert.equal(await page.locator(".info h1").innerText(), selection);
    assert.ok(await page.getByTitle("Playback").isVisible());
    console.log(
      "PASS shared pack actions, play/pause/resume, zoom, camera reset and Single selection",
    );
    await page.emulateMedia({ colorScheme: "dark" });
    await checkTheme("dark");
    await page.reload();
    await page.waitForSelector("canvas");
    await checkTheme("dark");
    await shot("dark");
    await title("Provider settings");
    assert.equal(await page.getByLabel("API key").count(), 0);
    assert.equal(await page.getByLabel("Endpoint").count(), 0);
    await shot("settings");
    await click("Done");
    const pasteImages = (types: string[], size = 1) =>
      prompt.evaluate(
        (box, { types, size }) => {
          const clipboardData = new DataTransfer();
          for (const type of types) {
            clipboardData.items.add(
              new File([new Uint8Array(size)], "ref", { type }),
            );
          }
          box.dispatchEvent(
            new ClipboardEvent("paste", { bubbles: true, clipboardData }),
          );
        },
        { types, size },
      );
    await page.setViewportSize({ width: 1280, height: 720 });
    await prompt.fill("a".repeat(700));
    assert.ok(await transcript.evaluate((el) => el.clientHeight >= 95));
    await click("Add a curious idle head tilt");
    assert.equal(await prompt.textContent(), "Add a curious idle head tilt");
    await prompt.press("End");
    await prompt.press("Shift+Enter");
    await page.keyboard.insertText("Second line");
    assert.match(await prompt.innerText(), /head tilt\n+Second line/);
    assert.equal(await transcript.locator("[data-message-id]").count(), 0);
    await title("New chat");
    await prompt.press("ControlOrMeta+z");
    assert.ok(!(await prompt.innerText()).includes("Second line"));
    await prompt.fill("Keep this draft");
    await pasteImages(["image/jpeg", "image/webp"]);
    await click("2 images ×");
    assert.equal(await prompt.textContent(), "Keep this draft");
    for (const [type, size] of [
      ["image/gif", 1],
      ["image/png", 8388609],
    ] as const) {
      await pasteImages([type], size);
      await page.getByText(/Use up to 10 PNG/).waitFor();
      assert.equal(await page.getByText(/images ×/).count(), 0);
      await title("New chat");
    }
    await pasteImages(Array(11).fill("image/png"));
    await page.getByText(/Use up to 10 PNG/).waitFor();
    await click("10 images ×");
    await title("New chat");
    console.log(
      "PASS multi-image paste, draft preservation, removal, type, size and count limits",
    );
    await page.locator("input[type=file]").setInputFiles({
      name: "palette.png",
      mimeType: "image/png",
      buffer: Buffer.from(
        unzipSync(
          unzipSync(readFileSync("../outputs/Fabric.zip"))["studio-java.zip"],
        )["assets/studio/textures/entity/frostfin.png"],
      ),
    });
    await prompt.evaluate(async (box) => {
      const canvas = document.createElement("canvas");
      const clipboardData = new DataTransfer();
      const png = await new Promise<Blob>((resolve) =>
        canvas.toBlob((blob) => resolve(blob!)),
      );
      clipboardData.items.add(new File([png], "paste.png", { type: png.type }));
      box.dispatchEvent(
        new ClipboardEvent("paste", { bubbles: true, clipboardData }),
      );
    });
    await page.getByText("2 images ×", { exact: true }).waitFor();
    await send("Design a lilac forest dragon called Moonwing.");
    await page.setViewportSize(viewport);
    await page.getByText(/Shaping/).waitFor();
    await shot("progress");
    await page.getByRole("heading", { name: "Moonwing" }).waitFor();
    await shot("generated");
    await send("Wider wings with gold tips. Tame it with carrots.");
    await page.getByText(/Widened/).waitFor();
    assert.ok(image && context && streamed && rejected);
    console.log(
      "PASS real Next route, fixture model fallback, image, SSE, non-stream refinement and history",
    );
    await send(
      "Tilt the head when idle, hold a bow while sitting, snap when attacking and jump when startled.",
    );
    await page
      .locator(".clip-name")
      .filter({ hasText: "Curious tilt" })
      .waitFor();
    const surface = page.locator("canvas"),
      frame = await surface.screenshot();
    await pause(450);
    assert.ok(!frame.equals(await surface.screenshot()));
    await shot("custom-poses");
    await click("Sit");
    await page.locator(".clip-name").filter({ hasText: "Held pose" }).waitFor();
    await pause(300);
    const held = await surface.screenshot();
    await pause(400);
    assert.ok(held.equals(await surface.screenshot()));
    console.log("PASS animation patch, moving idle loop and held sit pose");
    // Both clips animate only the head. Measure the bottom of the opaque model,
    // not a label or the translucent shadow/grid. The jump outlasts its clip.
    for (const name of ["Custom fright", "Attack"]) {
      const rows = await page
        .locator(".play")
        .getByRole("button", { name, exact: true })
        .evaluate(async (button) => {
          const canvas =
            document.querySelector<HTMLCanvasElement>(".scene canvas")!;
          const probe = document.createElement("canvas");
          probe.width = probe.height = 100;
          const ctx = probe.getContext("2d", { willReadFrequently: true })!;
          const rows: number[] = [];
          const start = performance.now();
          let playing = false;
          while (performance.now() - start < 5000) {
            await new Promise(requestAnimationFrame);
            ctx.clearRect(0, 0, 100, 100);
            ctx.drawImage(canvas, 0, 0, 100, 100);
            const { data } = ctx.getImageData(0, 0, 100, 100);
            // The one-shot can hand off to Idle without drawing on that tick.
            if (data.every((v) => v === 0)) continue;
            const i = data.findLastIndex((v, i) => i % 4 === 3 && v > 240);
            if (i < 0) throw Error("Missing creature during playback");
            rows.push(Math.floor(i / 400));
            if (rows.length === 1) (button as HTMLButtonElement).click();
            else if (button.getAttribute("aria-pressed") === "true")
              playing = true;
            else if (playing) return rows;
          }
          throw Error("Expected a one-shot followed by a rendered idle frame");
        });
      const rise = rows[0] - Math.min(...rows);
      assert.ok(
        name === "Custom fright" ? rise > 12 : rise <= 1,
        `${name}: ${rise}% rise`,
      );
      assert.ok(
        Math.abs(rows.at(-1)! - rows[0]) <= 1,
        `${name} must finish grounded`,
      );
    }
    console.log("PASS rendered event takeoff, landing and grounded attack");
    await click("Fly");
    await pause(950);
    await title("Playback");
    const canvas = page.locator("canvas"),
      before = await canvas.screenshot();
    await page.mouse.move(640, 450);
    await page.mouse.down();
    await page.mouse.move(850, 515, { steps: 24 });
    await page.mouse.up();
    await pause(600);
    const after = await canvas.screenshot();
    assert.ok(!before.equals(after));
    await page.mouse.wheel(0, 260);
    await pause(600);
    assert.ok(!after.equals(await canvas.screenshot()));
    await title("Reset camera");
    await title("Playback");
    await click("Walk");
    await click("Adult ↕");
    await shot("baby");
    await click("Baby ↕");
    await click("Sit");
    await title("Ground grid");
    await title("Lighting");
    await title("Lighting");
    await title("Ground grid");
    await click("Idle");
    console.log(
      "PASS camera orbit, zoom, reset, grid, lighting, playback and variants",
    );
    await page.getByLabel("Health").fill("42");
    await page.keyboard.press("Tab");
    await click("Parts");
    await page.getByLabel("Body part").selectOption("head");
    await page.getByLabel("X", { exact: true }).first().fill("16");
    await page.keyboard.press("Tab");
    assert.equal(
      await page.getByLabel("X", { exact: true }).first().inputValue(),
      "16",
    );
    await shot("parts");
    await click("Behavior");
    assert.equal(await page.getByLabel("Taming item").inputValue(), "carrot");
    await page.emulateMedia({ colorScheme: "light" });
    await checkTheme("light");
    assert.equal(await page.getByLabel("Taming item").inputValue(), "carrot");
    console.log(
      "PASS OS themes on load, live changes, retained edits and no theme button",
    );
    await send("Try another variation");
    await page.locator("article [role=alert]").waitFor();
    await shot("recovery");
    assert.equal(await page.locator("h1").innerText(), "Moonwing");
    await click("Retry job");
    await page.locator("article [role=alert]").waitFor({ state: "hidden" });
    await transcript
      .locator('[data-quotable-role="assistant"]')
      .last()
      .filter({ hasText: /Widened/ })
      .waitFor();
    await click("Behavior");
    await page.getByLabel("Temperament").selectOption("Neutral");
    const movement = page.getByRole("combobox", { name: "Movement" });
    await movement.selectOption("walk");
    const trees = page.getByLabel("Seek trees");
    await trees.selectOption("both");
    await page
      .locator('.play [aria-pressed="true"]')
      .filter({ hasText: "Climb" })
      .waitFor();
    assert.ok(await movement.isDisabled());
    assert.equal(
      await page.getByLabel("Max climb (blocks)").inputValue(),
      "16",
    );
    assert.equal(
      await page.getByLabel("Canopy rest (ticks)").inputValue(),
      "160",
    );
    await page.getByLabel("Carry offspring").selectOption("on");
    await page.getByText(/One baby rides its parent/).waitFor();
    assert.ok(
      await page
        .getByLabel("Breeding item")
        .getByRole("option", { name: "none" })
        .isDisabled(),
    );
    await page.getByLabel("Carry offspring").selectOption("off");
    await trees.selectOption("off");
    for (const [profile, action] of [
      ["swim", "Swim"],
      ["amphibious", "Swim"],
      ["climb", "Climb"],
      ["walk", "Walk"],
      ["fly", "Fly"],
      ["hover", "Fly"],
    ]) {
      await movement.selectOption(profile);
      await page
        .locator('.play [aria-pressed="true"]')
        .filter({ hasText: action })
        .waitFor();
      assert.equal(
        await page.getByLabel("Fit Paper collision").inputValue(),
        profile === "walk" ? "off" : "on",
      );
    }
    await page
      .locator(".clip-name")
      .filter({ hasText: /Curious tilt .* · Fly/ })
      .waitFor();
    await page.getByLabel("Fly only in combat").selectOption("on");
    await page.getByLabel(/Cruise height/).fill("12");
    await page.keyboard.press("Tab");
    await page.getByText("Hover · 12 blocks").waitFor();
    await page.getByLabel(/Cruise height/).fill("2.5");
    await page.keyboard.press("Tab");
    await page.getByText("Hover · 2.5 blocks").waitFor();
    await page.getByLabel("Fall damage").selectOption("off");
    await page.getByLabel(/Step height/).fill("1.25");
    await page.keyboard.press("Tab");
    await page.getByLabel("Fit Paper collision").selectOption("off");
    await title("Playback");
    await pause(400);
    const hidden = await canvas.screenshot();
    await title("Show collision box");
    await pause(300);
    const adult = await canvas.screenshot();
    assert.ok(!hidden.equals(adult));
    await click("Adult ↕");
    await shot("spatial");
    assert.ok(!adult.equals(await canvas.screenshot()));
    await click("Baby ↕");
    await title("Show collision box");
    await title("Playback");
    console.log(
      "PASS spatial profiles, return to walking, hover altitude and adult/baby collision display",
    );
    await click("Add health phase");
    const group = (title: string) =>
      page.locator(".advanced summary").filter({ hasText: title }).click();
    await group("Personality");
    await page.getByLabel(/Curiosity/).press("End");
    await group("Conditional rules");
    await click("Add rule");
    await group("1. health below");
    const applies = page.getByRole("combobox", { name: "Applies to" });
    const when = page.getByRole("combobox", { name: "When", exact: true });
    await applies.selectOption("Wild");
    await when.selectOption("tamed");
    await when.selectOption("health_below");
    assert.equal(await applies.inputValue(), "Any");
    await group("Projectiles");
    await click("Add projectile");
    await group("Attacks");
    await click("Add attack");
    await group("strike_1");
    await click("Add health phase");
    const phase = page.getByRole("combobox", {
      name: "Health phase",
      exact: true,
    });
    await phase.selectOption("2");
    await page.getByText("Unlink attacks before removing phase 2.").waitFor();
    await click("Remove phase 1");
    assert.equal(await phase.inputValue(), "1");
    await phase.selectOption("");
    const linked = page.getByRole("combobox", {
      name: "Projectile",
      exact: true,
    });
    await linked.selectOption("bolt_1");
    await group("bolt_1 · straight");
    await page.getByText("Unlink attacks before removing.").waitFor();
    await page.getByLabel("Projectile ID").fill("ice");
    await page.keyboard.press("Tab");
    assert.equal(await linked.inputValue(), "ice");
    await page.setViewportSize({ width: 390, height: 844 });
    await prompt.scrollIntoViewIfNeeded();
    assert.ok(
      await transcript.evaluate(
        (el) => el.clientHeight >= 95 && el.scrollWidth <= el.clientWidth + 1,
      ),
    );
    await shot("chat-narrow");
    assert.ok(
      await page
        .locator(".advanced")
        .evaluate((el) => el.scrollWidth <= el.clientWidth + 1),
    );
    await page.getByText("Saved · Shared").waitFor();
    await page.reload();
    await page.getByRole("heading", { name: "Moonwing" }).waitFor();
    await click("Simulate");
    const arena = page.locator(".arena");
    await arena.getByText("APPROACH", { exact: true }).waitFor();
    assert.ok(
      await arena.evaluate((el) => el.scrollWidth <= el.clientWidth + 1),
    );
    await arena.locator("h4").first().scrollIntoViewIfNeeded();
    await shot("simulation-narrow");
    await page.setViewportSize(viewport);
    const barrier = arena.getByLabel(/Midpoint obstacle/);
    await barrier.press("End");
    assert.ok(
      await arena.getByRole("button", { name: /Sight blocked/ }).isDisabled(),
    );
    await barrier.press("Home");
    const fire = arena.getByRole("button", { name: /strike_1.*damage/ });
    const snap = page
      .locator(".clip-name")
      .filter({ hasText: "Snap · One shot" });
    await fire.click();
    await snap.waitFor();
    await arena.getByText(/strike_1 hit/).waitFor();
    await arena.getByRole("button", { name: "Pause", exact: true }).click();
    assert.ok(await arena.locator("polyline").getAttribute("points"));
    await arena.getByLabel(/Health/).press("Home");
    await arena.getByText("FLEE", { exact: true }).waitFor();
    await arena.getByText(/Phase 1 · Speed/).waitFor();
    await click("Step 1t");
    await shot("simulation");
    await arena.getByRole("button", { name: "Reset", exact: true }).click();
    assert.equal(await arena.locator("polyline").getAttribute("points"), "");
    await arena.getByLabel(/Health/).press("End");
    await arena.getByText(/Phase 0 · Speed/).waitFor();
    await snap.waitFor({ state: "hidden" });
    await fire.click();
    await snap.waitFor();
    await arena.getByRole("button", { name: "Reset", exact: true }).click();
    console.log(
      "PASS saved rules and projectile links, phase remapping, narrow panels, flight and repeated attack cues",
    );
    await click("Basics");
    await page.getByLabel("Health").fill("42");
    await page.keyboard.press("Tab");
    await page.getByText("Ember Fox", { exact: false }).first().click();
    assert.equal(await page.getByLabel("Health").inputValue(), "24");
    await shot("switch");
    await title("Duplicate");
    page.once("dialog", (d) => d.accept());
    await title("Remove");
    await title("Add creature");
    page.once("dialog", (d) => d.accept());
    await title("Remove");
    await title("New chat");
    await click("Export pack");
    await shot("export");
    const loaderDownload = page.waitForEvent("download");
    await click("Paper plugin JAR");
    const loader = await loaderDownload;
    const jar = unzipSync(readFileSync(await loader.path()));
    assert.ok(jar["mcai-settings.yml"]);
    const version = strFromU8(jar["plugin.yml"]).match(/^version: ['"]?([\d.]+)/m)?.[1];
    assert.ok(version && loader.suggestedFilename().startsWith(`LongNoseMonkey-${version}-`));
    for (const name of ["Paper + Geyser", "Fabric", "Bedrock"]) {
      const promise = page.waitForEvent("download");
      await click(name);
      const down = await promise;
      const files = unzipSync(readFileSync(await down.path()));
      if (name !== "Bedrock") {
        if (name === "Fabric") {
          assert.match(down.suggestedFilename(), /\.jar$/);
          assert.ok(files["fabric.mod.json"]);
          assert.ok(files["assets/studio/items/mosswing_spawn_egg.json"]);
        }
        const raw = strFromU8(
          files[name === "Fabric" ? "studio/creatures.json" : "creatures.json"],
        );
        const { engine } = JSON.parse(raw).creatures[0];
        assert.deepEqual(engine.movement, {
          type: "hover",
          altitude: 2.5,
          combatOnly: true,
        });
        assert.deepEqual(engine.physics, {
          fallDamage: false,
          stepHeight: 1.25,
          fitCollision: false,
        });
        assert.equal(engine.personality.curiosity, 1);
        assert.deepEqual(engine.rules[0], {
          when: "health_below",
          action: "flee",
          priority: 50,
          belowHealth: 0.3,
        });
        assert.equal(engine.attacks[0].projectile, "ice");
        assert.equal(engine.projectiles[0].id, "ice");
        assert.equal(engine.phases.length, 1);
        assert.equal(JSON.parse(raw).creatures[0].health, 42);
        assert.deepEqual(
          JSON.parse(raw).creatures[0].animations.map(
            (clip: { trigger: string }) => clip.trigger,
          ),
          ["idle", "sit", "custom_fright", "attack"],
        );
        assert.deepEqual(engine.events, [
          { on: "custom_fright", actions: [{ type: "hop", delay: 4 }] },
        ]);
        assert.ok(!raw.includes("fixture-only"));
      } else {
        const bp = unzipSync(files["Woodland-BP.mcpack"]);
        const mob = JSON.parse(strFromU8(bp["entities/mosswing.json"]))[
          "minecraft:entity"
        ];
        assert.ok(
          mob.component_groups["studio:air"]["minecraft:navigation.hover"],
        );
        assert.ok(
          mob.component_groups["studio:ground"]["minecraft:navigation.walk"],
        );
        assert.deepEqual(mob.description.scripts.animate, ["flight", "health"]);
        assert.ok(bp["entities/mosswing.strike_1.json"]);
      }
    }
    assert.deepEqual(issues, []);
    console.log(
      "PASS invalid output, retry, editing, isolation, collection, both themes and three downloads",
    );
    await pause(800);
    await ctx.close();
    await video.saveAs(process.env.STUDIO_VIDEO ?? "../build/workflow.webm");
  } finally {
    next.kill();
    fixture.close();
    await browser.close();
  }
}
run().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
