// ask_bot timeout end to end: a peer that runs longer than the configured
// ask ceiling returns a "still working" note to the asker instead of a fake
// "timed out" reply mirrored as if the peer had said it. The old 4-minute
// hard ceiling cut real tool work short; the default is now 20 minutes and
// overridable for tests.
import { spawn, type ChildProcess } from "node:child_process";
import { chmodSync, mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterAll, beforeAll, describe, expect, it } from "vitest";

import { removeTempDir, waitForExit } from "./testing/cleanup.ts";

const SERVER_DIR = dirname(fileURLToPath(import.meta.url));
const FAKE_CLI = join(SERVER_DIR, "testing", "fake-acp-cli.ts");
const PORT = 28800 + Math.floor(Math.random() * 10_000);
const BASE = `http://127.0.0.1:${PORT}`;
const posixOnly = describe.skipIf(process.platform === "win32");

posixOnly("ask_bot timeout", () => {
  let child: ChildProcess;
  let home: string;
  let stderr = "";

  const api = async (method: string, path: string, body?: unknown): Promise<{ status: number; body: any }> => {
    const res = await fetch(`${BASE}${path}`, {
      method,
      headers: body ? { "content-type": "application/json" } : undefined,
      body: body ? JSON.stringify(body) : undefined,
    });
    return { status: res.status, body: await res.json() };
  };

  beforeAll(async () => {
    chmodSync(FAKE_CLI, 0o755);
    home = mkdtempSync(join(tmpdir(), "omb-ask-timeout-test-"));
    mkdirSync(join(home, ".kodbot"), { recursive: true });
    const gateFile = join(home, "never-open.gate");
    writeFileSync(
      join(home, ".kodbot", "config.json"),
      JSON.stringify({
        instances: {
          asker: {
            driver: "grokAgent",
            environment: { FAKE_ACP_MODE: "ask-peer" },
            config: { cli: FAKE_CLI, fullAuto: true },
          },
          gated: {
            driver: "grokAgent",
            environment: { FAKE_ACP_MODE: "echo-gated", FAKE_ACP_GATE_FILE: gateFile },
            config: { cli: FAKE_CLI, fullAuto: true },
          },
        },
      }),
    );
    const env: NodeJS.ProcessEnv = {
      HOME: home,
      USERPROFILE: home,
      OC_PORT: String(PORT),
      OC_ASK_BOT_TIMEOUT_MS: "1500",
    };
    if (process.env.PATH) env.PATH = process.env.PATH;
    if (process.env.SystemRoot) env.SystemRoot = process.env.SystemRoot;
    child = spawn(process.execPath, [join(SERVER_DIR, "index.ts")], {
      cwd: join(SERVER_DIR, ".."),
      env,
      stdio: ["ignore", "pipe", "pipe"],
    });
    child.stderr!.on("data", (c) => (stderr += c));
    const deadline = Date.now() + 20_000;
    for (;;) {
      try {
        const res = await fetch(`${BASE}/api/health`);
        if (res.ok) break;
      } catch {
        /* not up yet */
      }
      if (Date.now() > deadline) throw new Error(`server never came up. stderr:\n${stderr}`);
      await new Promise((r) => setTimeout(r, 150));
    }
  }, 30_000);

  afterAll(async () => {
    await waitForExit(child, { signal: "SIGTERM" });
    await removeTempDir(home);
  });

  it("returns a still-working note when the peer runs past the configured ask ceiling", async () => {
    const helper = (await api("POST", "/api/bots")).body.bot;
    await api("PATCH", `/api/bots/${helper.id}`, {
      name: "Slow Helper",
      modelSelection: { instanceId: "gated", model: "fake-model" },
    });
    const asker = (await api("POST", "/api/bots")).body.bot;
    await api("PATCH", `/api/bots/${asker.id}`, {
      name: "Asker",
      modelSelection: { instanceId: "asker", model: "fake-model" },
    });

    expect((await api("POST", `/api/bots/${asker.id}/messages`, { text: "ask the helper" })).status).toBe(202);
    const deadline = Date.now() + 10_000;
    let askerBot: any;
    for (;;) {
      const state = (await api("GET", "/api/bots")).body;
      askerBot = state.bots.find((b: any) => b.id === asker.id);
      const reply = askerBot?.messages.findLast((m: any) => m.role === "bot" && m.kind === "text");
      if (!askerBot?.busy && reply?.text?.includes("still working after 1 minute")) break;
      if (Date.now() > deadline) {
        throw new Error(
          `ask_bot did not return the timeout note. asker tail: ${JSON.stringify(askerBot?.messages.slice(-8))}\nstderr: ${stderr.slice(-2000)}`,
        );
      }
      await new Promise((r) => setTimeout(r, 150));
    }
    const reply = askerBot.messages.findLast((m: any) => m.role === "bot" && m.kind === "text");
    expect(reply.text).toContain("still working after 1 minute");
    expect(reply.text).not.toContain("timed out waiting for the bot to reply");

    const group = (await api("GET", "/api/bots")).body.groups.find(
      (g: any) => g.name === "Asker ⇄ Slow Helper",
    );
    expect(group).toBeTruthy();
    const channel = (await api("GET", `/api/threads/${group.threadId}/messages?limit=200`)).body.messages;
    expect(
      channel.some(
        (m: any) =>
          m.kind === "activity" &&
          m.tool?.ok === false &&
          m.tool?.name?.includes("Slow Helper is still working after 1 minute — no reply yet"),
      ),
    ).toBe(true);
    expect(
      channel.some(
        (m: any) => m.kind === "text" && m.from?.botId === helper.id && m.text?.includes("timed out waiting"),
      ),
    ).toBe(false);
  }, 30_000);
});
