// Stopping a bot must reach the turn that is actually running, even after the
// active task (or room) changed while it was busy. Regression: a busy bot's
// task switch moved bot.threadId away from the live thread, so /interrupt
// targeted the newly selected (idle) task and the old turn kept running.
import { spawn, type ChildProcess } from "node:child_process";
import { chmodSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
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

posixOnly("stopping a busy bot across tasks and ACP tool details", () => {
  let child: ChildProcess;
  let home: string;
  let stderr = "";
  let hangRpcDump: string;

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

  beforeAll(async () => {
    chmodSync(FAKE_CLI, 0o755);
    home = mkdtempSync(join(tmpdir(), "omb-task-interrupt-"));
    mkdirSync(join(home, ".kodbot"), { recursive: true });
    hangRpcDump = join(home, "hang.rpc");
    writeFileSync(
      join(home, ".kodbot", "config.json"),
      JSON.stringify({
        instances: {
          hang: {
            driver: "grokAgent",
            environment: { FAKE_ACP_MODE: "hang", FAKE_ACP_RPC_DUMP: hangRpcDump },
            config: { cli: FAKE_CLI, fullAuto: true },
          },
          toolLoop: {
            driver: "grokAgent",
            environment: { FAKE_ACP_MODE: "tool-loop" },
            config: { cli: FAKE_CLI, fullAuto: true },
          },
        },
      }),
    );

    const env: NodeJS.ProcessEnv = {
      HOME: home,
      USERPROFILE: home,
      OC_PORT: String(PORT),
    };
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
      if (child.exitCode !== null) throw new Error(`server exited ${child.exitCode}. stderr:\n${stderr}`);
      await new Promise((r) => setTimeout(r, 150));
    }
  }, 30_000);

  afterAll(async () => {
    await waitForExit(child, { signal: "SIGTERM" });
    await removeTempDir(home);
  });

  it(
    "interrupts the running task even after switching to another task while busy",
    async () => {
      const created = (await api("POST", "/api/bots")).body.bot;
      await api("PATCH", `/api/bots/${created.id}`, {
        modelSelection: { instanceId: "hang", model: "fake-model" },
      });
      const threadA = created.threadId as string;
      const other = (await api("POST", `/api/bots/${created.id}/tasks`, { title: "Other task" })).body.task;
      const threadB = other.threadId as string;
      // Work in A, leave B available as the task the person switches to.
      expect((await api("POST", `/api/bots/${created.id}/tasks/${threadA}`)).status).toBe(200);

      expect((await api("POST", `/api/bots/${created.id}/messages`, { text: "long job in task A" })).status).toBe(202);
      await waitFor(async () => (await getBot(created.id)).busy === true, "task A turn to start");
      await waitFor(async () => {
        try {
          return readFileSync(hangRpcDump, "utf8").includes("session/prompt");
        } catch {
          return false;
        }
      }, "task A prompt in flight");

      // Viewing another task while the bot works must not make Stop miss.
      expect((await api("POST", `/api/bots/${created.id}/tasks/${threadB}`)).status).toBe(200);
      let snapshot = await getBot(created.id);
      expect(snapshot.threadId).toBe(threadB);
      expect(snapshot.busy).toBe(true);

      expect((await api("POST", `/api/bots/${created.id}/interrupt`)).status).toBe(200);
      await waitFor(async () => (await getBot(created.id)).busy === false, "the task A turn to stop");

      snapshot = await getBot(created.id);
      expect(snapshot.threadId).toBe(threadB);
      const events = readFileSync(join(home, ".kodbot", "events", `${threadA}.ndjson`), "utf8")
        .trim()
        .split("\n")
        .map((line) => JSON.parse(line));
      expect(events.filter((event) => event.type === "turn.completed").at(-1)).toMatchObject({
        ok: true,
        stopReason: "cancelled",
      });
    },
    45_000,
  );

  it(
    "escalates a second Stop press into an immediate emergency stop and drops queued sends",
    async () => {
      rmSync(hangRpcDump, { force: true });
      const created = (await api("POST", "/api/bots")).body.bot;
      await api("PATCH", `/api/bots/${created.id}`, {
        modelSelection: { instanceId: "hang", model: "fake-model" },
      });
      const botTextBefore = (await getBot(created.id)).messages.filter(
        (m: any) => m.role === "bot" && m.kind === "text",
      ).length;
      expect((await api("POST", `/api/bots/${created.id}/messages`, { text: "emergency job" })).status).toBe(202);
      await waitFor(async () => (await getBot(created.id)).busy === true, "emergency turn to start");
      await waitFor(async () => {
        try {
          return readFileSync(hangRpcDump, "utf8").includes("session/prompt");
        } catch {
          return false;
        }
      }, "emergency prompt in flight");

      const queued = await api("POST", `/api/bots/${created.id}/messages`, { text: "queued follow-up after stop" });
      expect(queued.body.queued).toBe(true);

      // First Stop: cooperative cancel with a grace period.
      const first = await api("POST", `/api/bots/${created.id}/interrupt`);
      expect(first.status).toBe(200);
      expect(first.body).toMatchObject({ ok: true, forced: false });
      expect((await getBot(created.id)).busy).toBe(true);

      // Second Stop while it is still active: hard kill now, drop the queue.
      const second = await api("POST", `/api/bots/${created.id}/interrupt`);
      expect(second.status).toBe(200);
      expect(second.body).toMatchObject({ ok: true, forced: true });

      let snapshot = await getBot(created.id);
      expect(snapshot.busy).toBe(false);
      expect(snapshot.messages.find((m: any) => m.text === "queued follow-up after stop")?.queued).toBeUndefined();

      // The discarded queue must not start a fresh turn on its own.
      await new Promise((resolve) => setTimeout(resolve, 800));
      snapshot = await getBot(created.id);
      expect(snapshot.busy).toBe(false);
      expect(snapshot.messages.filter((m: any) => m.role === "user" && m.text === "queued follow-up after stop")).toHaveLength(1);
      expect(snapshot.messages.filter((m: any) => m.role === "bot" && m.kind === "text")).toHaveLength(botTextBefore);

      const events = readFileSync(join(home, ".kodbot", "events", `${created.threadId}.ndjson`), "utf8")
        .trim()
        .split("\n")
        .map((line) => JSON.parse(line));
      expect(events.filter((event) => event.type === "turn.completed").at(-1)).toMatchObject({
        ok: true,
        stopReason: "cancelled",
      });
    },
    45_000,
  );

  it(
    "surfaces repeated OpenCode tool commands after ACP sends their rawInput",
    async () => {
      const created = (await api("POST", "/api/bots")).body.bot;
      await api("PATCH", `/api/bots/${created.id}`, {
        modelSelection: { instanceId: "toolLoop", model: "fake-model" },
      });

      expect((await api("POST", `/api/bots/${created.id}/messages`, { text: "run the same command" })).status).toBe(202);
      let snapshot: any;
      await waitFor(async () => {
        snapshot = await getBot(created.id);
        return !snapshot.busy && snapshot.messages.some((m: any) => m.role === "bot" && m.kind === "text");
      }, "the repeated-tool turn to settle");

      const toolNames = snapshot.messages
        .filter((m: any) => m.kind === "activity")
        .map((m: any) => m.tool?.name ?? "");
      expect(toolNames).toContain("shell: echo same");
      expect(toolNames.some((name: string) => /Same call repeated 5×/.test(name))).toBe(true);
    },
    30_000,
  );
});
