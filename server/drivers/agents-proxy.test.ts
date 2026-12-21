// Contract test for the agent-to-agent comms MCP proxy (agents-proxy.ts):
// spawn it exactly the way a driver's mcpServers entry does (process.execPath
// + entry file + env) against a scripted stub of the harness's /api/internal
// endpoints, and drive the MCP stdio surface end to end. No shebang, no
// shell — plain node child, so this runs on every OS like index.test.ts.
import { spawn, type ChildProcess } from "node:child_process";
import { createServer, type Server } from "node:http";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";
import { afterAll, beforeAll, describe, expect, it } from "vitest";

const PROXY = join(dirname(fileURLToPath(import.meta.url)), "agents-proxy.ts");
const TOKEN = "test-comms-token";

// scripted harness stub
let stub: Server;
let stubPort = 0;
let lastAuth: string | undefined;
let lastAskBody: any = null;
let askResponse: unknown = { botName: "Helper", text: "hi from helper" };
let lastDelegateBody: any = null;
let delegateResponse: unknown = { queued: true, message: "Delegation queued." };
let lastTeamMessageBody: any = null;
let teamMessageResponse: unknown = { room: { id: "room-1", name: "SEO" }, repliesQueued: 1 };
let lastRoomQuery: string | null = null;

let child: ChildProcess;
const pending = new Map<number, (msg: any) => void>();
let nextId = 100;

function rpc(method: string, params?: unknown): Promise<any> {
  return new Promise((resolve, reject) => {
    const id = nextId++;
    pending.set(id, resolve);
    child.stdin!.write(JSON.stringify({ jsonrpc: "2.0", id, method, params }) + "\n");
    setTimeout(() => {
      if (pending.delete(id)) reject(new Error(`${method} timed out`));
    }, 10_000).unref?.();
  });
}
const callTool = (name: string, args: unknown) => rpc("tools/call", { name, arguments: args });

beforeAll(async () => {
  stub = createServer((req, res) => {
    lastAuth = req.headers.authorization;
    if (req.headers.authorization !== `Bearer ${TOKEN}`) {
      res.writeHead(401, { "content-type": "application/json" });
      return res.end(JSON.stringify({ error: "unauthorized" }));
    }
    if (req.method === "GET" && req.url?.startsWith("/api/internal/team")) {
      res.writeHead(200, { "content-type": "application/json" });
      return res.end(JSON.stringify({
        team: {
          id: "team-1",
          name: "SEO",
          leader: "Asker",
          room: { id: "room-1", name: "SEO", threadId: "room-thread-1" },
          members: [
            { id: "bot-asker", name: "Asker", leader: true },
            { id: "bot-helper", name: "Helper", leader: false },
          ],
        },
      }));
    }
    if (req.method === "GET" && req.url?.startsWith("/api/internal/rooms")) {
      res.writeHead(200, { "content-type": "application/json" });
      return res.end(
        JSON.stringify({
          rooms: [
            {
              id: "room-1",
              name: "SEO",
              kind: "team-room",
              team: "SEO",
              members: [
                { id: "bot-asker", name: "Asker" },
                { id: "bot-helper", name: "Helper" },
              ],
              lastMessage: { from: "Helper", text: "hello room" },
            },
            {
              id: "dm-1",
              name: "Asker ⇄ Helper",
              kind: "channel",
              members: [
                { id: "bot-asker", name: "Asker" },
                { id: "bot-helper", name: "Helper" },
              ],
              lastMessage: null,
            },
          ],
        }),
      );
    }
    if (req.method === "GET" && req.url?.startsWith("/api/internal/room")) {
      lastRoomQuery = req.url;
      res.writeHead(200, { "content-type": "application/json" });
      return res.end(
        JSON.stringify({
          room: {
            id: "room-1",
            name: "SEO",
            kind: "team-room",
            team: "SEO",
            members: [
              { id: "bot-asker", name: "Asker" },
              { id: "bot-helper", name: "Helper" },
            ],
          },
          total: 2,
          messages: [
            { id: "m1", at: 1797852000000, role: "bot", from: "Helper", botId: "bot-helper", text: "hello room" },
            { id: "m2", at: 1797852060000, role: "user", from: "Deso", text: "next step" },
          ],
        }),
      );
    }
    if (req.method === "GET" && req.url?.startsWith("/api/internal/agents")) {
      res.writeHead(200, { "content-type": "application/json" });
      return res.end(
        JSON.stringify({
          bots: [{ id: "bot-helper", name: "Helper", model: "fake-model", busy: false }],
        }),
      );
    }
    if (req.method === "POST" && req.url === "/api/internal/ask-bot") {
      let data = "";
      req.on("data", (c) => (data += c));
      req.on("end", () => {
        lastAskBody = JSON.parse(data);
        res.writeHead(200, { "content-type": "application/json" });
        res.end(JSON.stringify(askResponse));
      });
      return;
    }
    if (req.method === "POST" && req.url === "/api/internal/delegate-bot") {
      let data = "";
      req.on("data", (c) => (data += c));
      req.on("end", () => {
        lastDelegateBody = JSON.parse(data);
        res.writeHead(200, { "content-type": "application/json" });
        res.end(JSON.stringify(delegateResponse));
      });
      return;
    }
    if (req.method === "POST" && req.url === "/api/internal/team/message") {
      let data = "";
      req.on("data", (c) => (data += c));
      req.on("end", () => {
        lastTeamMessageBody = JSON.parse(data);
        res.writeHead(200, { "content-type": "application/json" });
        res.end(JSON.stringify(teamMessageResponse));
      });
      return;
    }
    res.writeHead(404, { "content-type": "application/json" });
    res.end(JSON.stringify({ error: "unknown" }));
  });
  await new Promise<void>((r) => stub.listen(0, "127.0.0.1", r));
  stubPort = (stub.address() as { port: number }).port;

  child = spawn(process.execPath, [PROXY], {
    env: {
      ...process.env,
      OC_HARNESS_URL: `http://127.0.0.1:${stubPort}`,
      OC_BOT_ID: "bot-asker",
      OC_THREAD_ID: "thread-asker-routine",
      OC_COMMS_TOKEN: TOKEN,
      OC_TURN_DEPTH: "0",
    },
    stdio: ["pipe", "pipe", "inherit"],
  });
  let buf = "";
  child.stdout!.on("data", (c) => {
    buf += c;
    let nl;
    while ((nl = buf.indexOf("\n")) !== -1) {
      const line = buf.slice(0, nl);
      buf = buf.slice(nl + 1);
      if (!line.trim()) continue;
      const msg = JSON.parse(line);
      pending.get(msg.id)?.(msg);
      pending.delete(msg.id);
    }
  });
});

afterAll(async () => {
  child?.kill();
  await new Promise<void>((r) => stub.close(() => r()));
});

describe("agents-proxy MCP surface", () => {
  it("answers the MCP handshake and lists all three tools", async () => {
    const init = await rpc("initialize", { protocolVersion: "2024-11-05" });
    expect(init.result.serverInfo.name).toContain("agents");
    const list = await rpc("tools/list");
    expect(list.result.tools.map((t: { name: string }) => t.name)).toEqual([
      "list_bots",
      "list_rooms",
      "read_room",
      "ask_bot",
      "post_to_team",
      "team_status",
      "create_team",
      "add_team_member",
      "remove_team_member",
      "transfer_team_leadership",
      "leave_team",
      "delegate_bot",
    ]);
  });

  it("list_rooms renders member rooms and channels with previews", async () => {
    const res = await callTool("list_rooms", {});
    const text = res.result.content[0].text;
    expect(text).toContain('SEO [id: room-1]');
    expect(text).toContain("team room");
    expect(text).toContain("Asker ⇄ Helper [id: dm-1]");
    expect(text).toContain("last Helper: hello room");
  });

  it("read_room sends the room name/limit and formats the transcript", async () => {
    const res = await callTool("read_room", { name: "SEO", limit: 5 });
    const text = res.result.content[0].text;
    expect(text).toContain("Room: SEO [id: room-1]");
    expect(text).toContain("Members: Asker, Helper");
    expect(text).toContain("Showing 2 of 2 messages");
    expect(text).toContain("[11:20 UTC] Helper: hello room");
    expect(text).toContain("[11:21 UTC] Deso: next step");
    expect(lastRoomQuery).toContain("self=bot-asker");
    expect(lastRoomQuery).toContain("name=SEO");
    expect(lastRoomQuery).toContain("limit=5");
  });

  it("list_bots renders the roster and authenticates with the shared token", async () => {
    const res = await callTool("list_bots", {});
    const text = res.result.content[0].text;
    expect(text).toContain("Helper");
    expect(text).toContain("bot-helper");
    expect(lastAuth).toBe(`Bearer ${TOKEN}`);
  });

  it("team_status renders the leader, members and shared room", async () => {
    const res = await callTool("team_status", {});
    expect(res.result.content[0].text).toContain("Team: SEO");
    expect(res.result.content[0].text).toContain("Asker (leader)");
    expect(res.result.content[0].text).toContain("Room: SEO [id: room-1]");
    expect(res.result.content[0].text).toContain("bot-helper");
  });

  it("post_to_team posts the message to the internal team room endpoint with the source thread", async () => {
    const res = await callTool("post_to_team", { message: "@Helper please review" });
    expect(res.result.content[0].text).toContain('Posted to team room "SEO"');
    expect(res.result.content[0].text).toContain("Teammates were notified");
    expect(lastTeamMessageBody).toEqual({
      fromBotId: "bot-asker",
      fromThreadId: "thread-asker-routine",
      message: "@Helper please review",
    });
    expect(res.result.isError).toBeFalsy();
  });

  it("post_to_team requires a message", async () => {
    const res = await callTool("post_to_team", { message: "  " });
    expect(res.result.isError).toBe(true);
    expect(res.result.content[0].text).toContain("needs message");
  });

  it("ask_bot forwards sender + depth and returns the reply with its channel reference", async () => {
    askResponse = {
      botName: "Helper",
      text: "hi from helper",
      channel: { id: "dm-1", name: "Asker ⇄ Helper" },
    };
    const res = await callTool("ask_bot", { bot_id: "bot-helper", message: "ping" });
    expect(res.result.content[0].text).toContain("Helper replied:");
    expect(res.result.content[0].text).toContain("hi from helper");
    expect(res.result.content[0].text).toContain('Exchange kept in room "Asker ⇄ Helper" [id: dm-1]');
    expect(lastAskBody).toMatchObject({
      fromBotId: "bot-asker",
      fromThreadId: "thread-asker-routine",
      toBotId: "bot-helper",
      message: "ping",
      depth: 0,
    });
  });

  it("renders a busy peer as a clean answer, not an error", async () => {
    askResponse = { busy: true };
    const res = await callTool("ask_bot", { bot_id: "bot-helper", message: "ping" });
    expect(res.result.content[0].text).toContain("busy");
    expect(res.result.isError).toBeFalsy();
  });

  it("reports a timed-out ask as still working instead of a fake reply", async () => {
    askResponse = {
      botName: "Helper",
      timedOut: true,
      text: '@Helper is still working after 20 minutes. Their reply will appear in the "Asker ⇄ Helper" channel.',
    };
    const res = await callTool("ask_bot", { bot_id: "bot-helper", message: "ping" });
    expect(res.result.content[0].text).toContain("still working");
    expect(res.result.content[0].text).not.toContain("Helper replied:");
    expect(res.result.isError).toBeFalsy();
  });

  it("surfaces the harness's depth refusal as a tool error", async () => {
    askResponse = { error: "message chains are limited to one hop" };
    const res = await callTool("ask_bot", { bot_id: "bot-helper", message: "ping" });
    expect(res.result.isError).toBe(true);
    expect(res.result.content[0].text).toContain("one hop");
  });

  it("forwards the source thread when queueing a delegation", async () => {
    delegateResponse = { queued: true, message: "Delegation queued." };
    const res = await callTool("delegate_bot", {
      bot_id: "bot-helper",
      message: "take this",
      reason: "follow-up",
    });
    expect(res.result.content[0].text).toContain("Delegation queued");
    expect(lastDelegateBody).toMatchObject({
      fromBotId: "bot-asker",
      fromThreadId: "thread-asker-routine",
      toBotId: "bot-helper",
      message: "take this",
      reason: "follow-up",
      depth: 0,
    });
  });

  it("returns queue refusal guidance to the agent as a tool error", async () => {
    delegateResponse = { error: "delegation chains are limited to one hop — do this one yourself" };
    const res = await callTool("delegate_bot", { bot_id: "bot-helper", message: "take this" });
    expect(res.result.isError).toBe(true);
    expect(res.result.content[0].text).toContain("do this one yourself");
  });

  it("rejects unknown tools with -32602", async () => {
    const res = await rpc("tools/call", { name: "made_up", arguments: {} });
    expect(res.error.code).toBe(-32602);
  });

  it("requires bot_id and message", async () => {
    const res = await callTool("ask_bot", { bot_id: "", message: "" });
    expect(res.result.isError).toBe(true);
  });
});
