// Message forwarding end to end: the server resolves the source message,
// stores attribution metadata, wakes an idle target bot, and queues behind a
// busy target instead of dropping the forward.
import { spawn, type ChildProcess } from "node:child_process";
import { chmodSync, mkdirSync, mkdtempSync, rmSync, writeFileSync } from "node:fs";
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

posixOnly("message forwarding and team rooms", () => {
  let child: ChildProcess;
  let home: string;
  let stderr = "";
  let gateFile: string;

  const api = async (method: string, path: string, body?: unknown): Promise<{ status: number; body: any }> => {
    const res = await fetch(`${BASE}${path}`, {
      method,
      headers: body ? { "content-type": "application/json" } : undefined,
      body: body ? JSON.stringify(body) : undefined,
    });
    return { status: res.status, body: await res.json() };
  };

  const getBot = async (id: string) =>
    (await api("GET", "/api/bots")).body.bots.find((b: any) => b.id === id);

  const waitFor = async (predicate: () => Promise<boolean>, what: string, ms = 25_000) => {
    const deadline = Date.now() + ms;
    while (!(await predicate())) {
      if (Date.now() > deadline) throw new Error(`timed out waiting for ${what}. stderr: ${stderr.slice(-2000)}`);
      await new Promise((r) => setTimeout(r, 200));
    }
  };

  const newBot = async (name: string, instanceId: string) => {
    const bot = (await api("POST", "/api/bots")).body.bot;
    await api("PATCH", `/api/bots/${bot.id}`, { name, modelSelection: { instanceId, model: "fake-model" } });
    return getBot(bot.id);
  };

  beforeAll(async () => {
    chmodSync(FAKE_CLI, 0o755);
    home = mkdtempSync(join(tmpdir(), "omb-forward-test-"));
    mkdirSync(join(home, ".kodbot"), { recursive: true });
    gateFile = join(home, "echo.gate");
    writeFileSync(
      join(home, ".kodbot", "config.json"),
      JSON.stringify({
        instances: {
          echo: {
            driver: "grokAgent",
            environment: { FAKE_ACP_MODE: "echo-gated" },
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
    const env: NodeJS.ProcessEnv = { HOME: home, USERPROFILE: home, OC_PORT: String(PORT) };
    if (process.env.PATH) env.PATH = process.env.PATH;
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

  it("forwards a bot message to another bot with attribution and a user note", async () => {
    const source = await newBot("Source Bot", "echo");
    const target = await newBot("Target Bot", "echo");
    const sourceText = source.messages.find((m: any) => m.role === "bot" && m.kind === "text" && m.text?.trim());
    expect(sourceText).toBeTruthy();

    const forwarded = await api("POST", `/api/bots/${target.id}/forward`, {
      threadId: source.threadId,
      messageId: sourceText.id,
      note: "please use this",
    });
    expect(forwarded.status).toBe(202);
    expect(forwarded.body.queued).toBeUndefined();

    let targetAfter: any;
    await waitFor(async () => {
      targetAfter = await getBot(target.id);
      return !targetAfter.busy && targetAfter.messages.some((m: any) => m.role === "bot" && m.kind === "text" && m.text?.startsWith("echo:"));
    }, "the target bot's reply");
    const reply = targetAfter.messages.findLast((m: any) => m.role === "bot" && m.kind === "text");
    expect(reply.text).toContain(
      `[Forwarded message from @${source.name}, another bot in this KodBot workspace. The user passed it along for your attention. User note: please use this.]`,
    );
    expect(reply.text).toContain(sourceText.text);

    const inbound = targetAfter.messages.find((m: any) => m.role === "user" && m.forwarded);
    expect(inbound).toMatchObject({
      text: sourceText.text,
      forwarded: {
        fromName: source.name,
        fromBotId: source.id,
        fromThreadId: source.threadId,
        messageId: sourceText.id,
        note: "please use this",
      },
    });
    expect(inbound.queued).toBeUndefined();
  });

  it("queues a forward behind a busy bot and drains it after the current turn", async () => {
    const source = await newBot("Queue Source", "echo");
    const target = await newBot("Queue Target", "gated");
    const sourceText = source.messages.find((m: any) => m.role === "bot" && m.kind === "text" && m.text?.trim());
    rmSync(gateFile, { force: true });
    expect((await api("POST", `/api/bots/${target.id}/messages`, { text: "first task" })).status).toBe(202);
    await waitFor(async () => (await getBot(target.id)).busy === true, "the target to be busy");

    const queued = await api("POST", `/api/bots/${target.id}/forward`, {
      threadId: source.threadId,
      messageId: sourceText.id,
      note: "after the current task",
    });
    expect(queued.status).toBe(202);
    expect(queued.body.queued).toBe(true);
    const waiting = await getBot(target.id);
    const queuedMessage = waiting.messages.find((m: any) => m.forwarded?.note === "after the current task");
    expect(queuedMessage.queued).toBe(true);
    expect(queuedMessage.text).toBe(sourceText.text);

    writeFileSync(gateFile, "open");
    let finalState: any;
    await waitFor(async () => {
      finalState = await getBot(target.id);
      return (
        !finalState.busy &&
        finalState.messages.some((m: any) => m.role === "bot" && m.kind === "text" && m.text?.includes(`@${source.name}`))
      );
    }, "the queued forward to drain", 30_000);
    const drained = finalState.messages.find((m: any) => m.forwarded?.note === "after the current task");
    expect(drained.queued).toBeUndefined();
    const replies = finalState.messages.filter((m: any) => m.role === "bot" && m.kind === "text");
    expect(replies.at(-1).text).toContain("after the current task");
    expect(replies.at(-1).text).toContain(sourceText.text);
  });

  it("rejects bogus sources and forwarding a bot's own message to itself", async () => {
    const bot = await newBot("Self Bot", "echo");
    const ownText = bot.messages.find((m: any) => m.role === "bot" && m.kind === "text" && m.text?.trim());
    const bogus = await api("POST", `/api/bots/${bot.id}/forward`, {
      threadId: bot.threadId,
      messageId: "missing-message",
    });
    expect(bogus.status).toBe(404);
    // Forwarding a bot's own message to itself is refused; forward a user
    // message if one exists, otherwise just check the source validation.
    const selfBot = await api("POST", `/api/bots/${bot.id}/forward`, {
      threadId: bot.threadId,
      messageId: ownText.id,
    });
    expect(selfBot.status).toBe(400);
  });

  it("creates a shared room automatically with a team and keeps its membership in sync", async () => {
    const leader = await newBot("Team Leader", "echo");
    const member = await newBot("Team Member", "echo");
    const created = await api("POST", "/api/teams", { name: "Forward Team", creatorBotId: leader.id });
    expect(created.status).toBe(201);
    expect(created.body.team.roomId).toBeTruthy();
    expect(created.body.group).toMatchObject({
      name: "Forward Team",
      memberIds: [leader.id],
    });

    const added = await api("POST", `/api/teams/${created.body.team.id}/members`, { botId: member.id });
    expect(added.status).toBe(200);
    const state = (await api("GET", "/api/bots")).body;
    const room = state.groups.find((group: any) => group.id === created.body.team.roomId);
    expect(room?.memberIds).toEqual(expect.arrayContaining([leader.id, member.id]));
  });
});
