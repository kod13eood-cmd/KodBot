// Agent-to-agent comms MCP proxy — spawned as an MCP server inside a bot's
// agent process (via the "agents" integration). Exposes three tools that
// let one bot talk to another, routed back through the harness so the
// harness stays the single owner of turns, permissions, and recursion
// limits:
//
//   list_bots()                          → the other bots in this workspace + their status
//   ask_bot(bot_id, msg)                 → send msg to that bot, wait, return its reply
//   post_to_team(msg)                    → post into the team's shared room (mentions trigger teammates)
//   team_status / create_team / ...      → manage the bot's team
//   delegate_bot(bot_id, msg, reason?)   → hand the task to a peer ASYNC: returns
//                                          immediately, the peer runs after your
//                                          current turn finishes (waiting for a
//                                          busy peer), the user sees the reply
//
// Speaks raw JSON-RPC 2.0 over stdio (no MCP SDK — house style, matches
// computer-proxy / permission-proxy). All state comes from env, injected by
// the harness when it builds the integration:
//   OC_HARNESS_URL  base URL of the harness (http://127.0.0.1:8799)
//   OC_BOT_ID       the calling bot's id (excluded from list_bots; sender)
//   OC_COMMS_TOKEN  shared secret for the localhost-only internal endpoints
//   OC_TURN_DEPTH   this turn's comms depth (the harness refuses recursion)
import { request as httpRequest } from "node:http";
import { request as httpsRequest } from "node:https";
import readline from "node:readline";

const HARNESS = process.env.OC_HARNESS_URL ?? "http://127.0.0.1:8799";
const BOT_ID = process.env.OC_BOT_ID ?? "";
const THREAD_ID = process.env.OC_THREAD_ID ?? "";
const TOKEN = process.env.OC_COMMS_TOKEN ?? "";
const DEPTH = Number(process.env.OC_TURN_DEPTH ?? "0") || 0;

const TOOLS = [
  {
    name: "list_bots",
    description:
      "List the other bots (agents) in this KodBot workspace you can message, with their model and whether they're busy. Call this before ask_bot to discover who's available.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "list_rooms",
    description:
      "List the rooms and bot⇄bot channels you belong to (your team room, user rooms, and your A ⇄ B exchange channels), with ids, members and the latest message preview. Use read_room to read a room's history.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "read_room",
    description:
      "Read recent messages from a room or bot⇄bot channel you belong to. Pass room_id (from list_rooms or team_status) or name; omit both for your team room. Use this to check room history, catch up on messages you missed, or recover a peer reply after an interrupted turn.",
    inputSchema: {
      type: "object",
      properties: {
        room_id: { type: "string", description: "Room id from list_rooms or team_status." },
        name: { type: "string", description: "Room name, for example the team room or an A ⇄ B channel." },
        limit: { type: "number", description: "How many recent messages to return (default 30, max 200)." },
      },
    },
  },
  {
    name: "ask_bot",
    description:
      "Send a message to another bot in this workspace and wait for its reply. Use it for a question or subtask; the target's final answer is returned to you as text and the exchange is kept in your A ⇄ B channel (readable with read_room). It waits while the target is busy and allows several minutes for real work to finish. For fire-and-forget handoffs use delegate_bot, or post_to_team for work visible in the shared team room.",
    inputSchema: {
      type: "object",
      properties: {
        bot_id: { type: "string", description: "The target bot's id (from list_bots)." },
        message: { type: "string", description: "What to say / ask the bot." },
      },
      required: ["bot_id", "message"],
    },
  },
  {
    name: "post_to_team",
    description:
      "Post a message into your team's shared room (creating the room if needed). Mention teammates with @Name to have them work and reply; every other team member is also woken to see the new message. Their replies are delivered back to you automatically as a new turn in this chat, so keep the task moving instead of stopping or asking the user to relay messages. Use ask_bot or delegate_bot for direct one-to-one work.",
    inputSchema: {
      type: "object",
      properties: {
        message: { type: "string", description: "Message to post in the team room. @Name mentions ask teammates to reply." },
      },
      required: ["message"],
    },
  },
  {
    name: "team_status",
    description:
      "Show the team you belong to, its leader, shared room, and members. Use this before posting to the team room, adding/removing members, transferring leadership, or leaving.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "create_team",
    description:
      "Create a team and become its leader. Only a bot that is not already in a team can create one. The creator is the first member and leader.",
    inputSchema: {
      type: "object",
      properties: { name: { type: "string", description: "Team name (1–80 characters)." } },
      required: ["name"],
    },
  },
  {
    name: "add_team_member",
    description:
      "Add another bot to your team. Only the team leader can call this. Bots can belong to only one team.",
    inputSchema: {
      type: "object",
      properties: { bot_id: { type: "string", description: "The bot id from list_bots." } },
      required: ["bot_id"],
    },
  },
  {
    name: "remove_team_member",
    description:
      "Remove another bot from your team. Only the team leader can call this; the leader cannot remove themselves.",
    inputSchema: {
      type: "object",
      properties: { bot_id: { type: "string", description: "The bot id from team_status or list_bots." } },
      required: ["bot_id"],
    },
  },
  {
    name: "transfer_team_leadership",
    description:
      "Make another member the team leader. Only the current leader can call this. Transfer leadership before leaving the team.",
    inputSchema: {
      type: "object",
      properties: { bot_id: { type: "string", description: "A current member who should become leader." } },
      required: ["bot_id"],
    },
  },
  {
    name: "leave_team",
    description:
      "Leave your current team. The leader must transfer leadership first; a non-leader leaves immediately.",
    inputSchema: { type: "object", properties: {} },
  },
  {
    name: "delegate_bot",
    description:
      "Hand a task to another bot ASYNCHRONOUSLY: returns immediately and the peer runs after your current turn finishes (or after the peer's current turn finishes if it is busy). Use this for long-running work without waiting. The user sees the peer's reply as its own turn and the team leader collects replies; you do NOT receive the reply inline.",
    inputSchema: {
      type: "object",
      properties: {
        bot_id: { type: "string", description: "The target bot's id (from list_bots)." },
        message: { type: "string", description: "What the peer should do / answer." },
        reason: { type: "string", description: "Optional one-line reason for the delegation (shown to the user as a chip)." },
      },
      required: ["bot_id", "message"],
    },
  },
];

type Json = Record<string, unknown>;
const send = (msg: Json) => process.stdout.write(JSON.stringify(msg) + "\n");
const ok = (id: unknown, result: unknown) => send({ jsonrpc: "2.0", id, result });
const rpcErr = (id: unknown, code: number, message: string) => send({ jsonrpc: "2.0", id, error: { code, message } });
const textResult = (id: unknown, text: string, isError = false) =>
  ok(id, { content: [{ type: "text", text }], isError });

// Long peer turns and team-room replies can wait many minutes. Node's fetch
// (undici) imposes a 5-minute headers timeout, so the localhost control
// calls use plain node:http with no client-side timeout instead.
function api(
  path: string,
  init?: { method?: string; body?: string; headers?: Record<string, string> },
): Promise<Json> {
  const url = new URL(HARNESS + path);
  const body = init?.body;
  const headers: Record<string, string | number> = {
    "content-type": "application/json",
    authorization: `Bearer ${TOKEN}`,
    ...(init?.headers ?? {}),
  };
  if (body !== undefined) headers["content-length"] = Buffer.byteLength(body);
  return new Promise((resolve, reject) => {
    const request = (url.protocol === "https:" ? httpsRequest : httpRequest)(
      {
        protocol: url.protocol,
        hostname: url.hostname,
        port: url.port || undefined,
        path: url.pathname + url.search,
        method: init?.method ?? "GET",
        headers,
      },
      (res) => {
        let data = "";
        res.setEncoding("utf8");
        res.on("data", (chunk) => (data += chunk));
        res.on("end", () => {
          let parsed: Json = {};
          try {
            parsed = JSON.parse(data || "{}") as Json;
          } catch {
            /* keep empty body */
          }
          if (!res.statusCode || res.statusCode < 200 || res.statusCode >= 300) {
            reject(new Error(String(parsed.error ?? `HTTP ${res.statusCode}`)));
            return;
          }
          resolve(parsed);
        });
      },
    );
    request.setTimeout(0);
    request.on("error", reject);
    if (body !== undefined) request.write(body);
    request.end();
  });
}

async function callTool(name: string, args: Json): Promise<{ text: string; isError?: boolean }> {
  if (name === "list_bots") {
    const r = await api(`/api/internal/agents?self=${encodeURIComponent(BOT_ID)}`);
    const bots = (r.bots as Array<Json>) ?? [];
    if (!bots.length) return { text: "No other bots in this workspace yet." };
    const lines = bots.map((b) => {
      const role = b.title ? ` — ${b.title}` : "";
      const about = b.description ? ` (${String(b.description).slice(0, 120)})` : "";
      return `- ${b.name}${role}${about} [id: ${b.id}, model: ${b.model}${b.busy ? ", busy" : ""}]`;
    });
    return { text: `Other bots you can message with ask_bot:\n${lines.join("\n")}` };
  }
  if (name === "list_rooms") {
    const r = await api(`/api/internal/rooms?self=${encodeURIComponent(BOT_ID)}`);
    const rooms = (r.rooms as Array<Json>) ?? [];
    if (!rooms.length) return { text: "You do not belong to any rooms or channels yet." };
    const lines = rooms.map((room) => {
      const kind =
        room.kind === "team-room" ? "team room" : room.kind === "channel" ? "bot channel" : "room";
      const members = ((room.members as Array<Json>) ?? []).map((m) => String(m.name)).join(", ");
      const last = room.lastMessage as Json | null | undefined;
      const preview = last ? ` — last ${String(last.from)}: ${String(last.text)}` : "";
      return `- ${String(room.name)} [id: ${String(room.id)}] (${kind}; members: ${members})${preview}`;
    });
    return { text: `Rooms and channels you belong to:\n${lines.join("\n")}` };
  }
  if (name === "read_room") {
    const params = new URLSearchParams({ self: BOT_ID });
    const roomId = String(args.room_id ?? "").trim();
    const roomName = String(args.name ?? "").trim();
    if (roomId) params.set("id", roomId);
    else if (roomName) params.set("name", roomName);
    const limit = Number(args.limit ?? 0);
    if (Number.isFinite(limit) && limit > 0) params.set("limit", String(Math.min(200, Math.trunc(limit))));
    const r = await api(`/api/internal/room?${params.toString()}`);
    const room = r.room as Json;
    const messages = (r.messages as Array<Json>) ?? [];
    const members = ((room.members as Array<Json>) ?? []).map((m) => String(m.name)).join(", ");
    const kind =
      room.kind === "team-room" ? `team room${room.team ? ` ${String(room.team)}` : ""}` : room.kind === "channel" ? "bot exchange channel" : "room";
    const header = `Room: ${String(room.name)} [id: ${String(room.id)}] (${kind})\nMembers: ${members}\nShowing ${messages.length} of ${String(r.total ?? messages.length)} messages`;
    if (!messages.length) return { text: `${header}\n\n(no messages yet)` };
    const lines = messages.map((m) => {
      const at = typeof m.at === "number" ? new Date(m.at).toISOString().slice(11, 16) : "??:??";
      const text = String(m.text ?? "");
      const clipped = text.length > 6000 ? `${text.slice(0, 5999)}…` : text;
      return `[${at} UTC] ${String(m.from)}: ${clipped}`;
    });
    return { text: `${header}\n\n${lines.join("\n\n")}` };
  }
  if (name === "ask_bot") {
    const toBotId = String(args.bot_id ?? "").trim();
    const message = String(args.message ?? "").trim();
    if (!toBotId || !message) return { text: "ask_bot needs bot_id and message.", isError: true };
    const r = await api(`/api/internal/ask-bot`, {
      method: "POST",
      body: JSON.stringify({ fromBotId: BOT_ID, fromThreadId: THREAD_ID, toBotId, message, depth: DEPTH }),
    });
    if (r.busy) return { text: `That bot is still busy after waiting — try again soon, or use delegate_bot to queue the work for later.` };
    if (r.timedOut) {
      return {
        text: String(
          r.text ??
            `That bot is still working and has not replied yet — its reply will appear in the shared channel; use delegate_bot or post_to_team for long work.`,
        ),
      };
    }
    if (r.error) return { text: `Couldn't reach that bot: ${r.error}`, isError: true };
    const channel = r.channel as Json | undefined;
    const historyNote = channel?.id
      ? `\n\n[Exchange kept in room "${String(channel.name)}" [id: ${String(channel.id)}]; use read_room to review it later.]`
      : "";
    return { text: `${r.botName ?? "Bot"} replied:\n${r.text ?? "(no reply)"}${historyNote}` };
  }
  if (name === "post_to_team") {
    const message = String(args.message ?? "").trim();
    if (!message) return { text: "post_to_team needs message.", isError: true };
    const r = await api("/api/internal/team/message", {
      method: "POST",
      body: JSON.stringify({ fromBotId: BOT_ID, fromThreadId: THREAD_ID, message }),
    });
    const room = r.room as Json | undefined;
    const replies = Number(r.repliesQueued ?? 0);
    const note = typeof r.note === "string" && r.note ? ` ${r.note}` : "";
    const fallback = replies ? " Teammates were notified in the room." : "";
    const roomId = room?.id ? ` [id: ${String(room.id)}]` : "";
    return {
      text: `Posted to team room "${String(room?.name ?? "team")}"${roomId}.${note || fallback}`,
    };
  }
  if (name === "team_status") {
    const r = await api(`/api/internal/team?self=${encodeURIComponent(BOT_ID)}`);
    const team = r.team as Json | null;
    if (!team) return { text: "You are not in a team. Create or join one before using post_to_team." };
    const members = (team.members as Array<Json>) ?? [];
    const room = team.room as Json | null | undefined;
    return {
      text: `Team: ${team.name}\nLeader: ${team.leader ?? "unknown"}\nRoom: ${
        room ? `${String(room.name)} [id: ${String(room.id)}]` : "none yet — post_to_team creates it"
      }\nMembers:\n${members
        .map((member) => `- ${member.name}${member.leader ? " (leader)" : ""} [id: ${member.id}]`)
        .join("\n")}`,
    };
  }
  if (name === "create_team") {
    const teamName = String(args.name ?? "").trim();
    if (!teamName) return { text: "create_team needs a name.", isError: true };
    const r = await api("/api/internal/team/create", {
      method: "POST",
      body: JSON.stringify({ botId: BOT_ID, name: teamName }),
    });
    const room = r.room as Json | undefined;
    return {
      text: `Created team "${String((r.team as Json).name)}" with shared room "${String(room?.name ?? (r.team as Json).name)}" — you are its leader. Use post_to_team to post there.`,
    };
  }
  if (name === "add_team_member") {
    const target = String(args.bot_id ?? "").trim();
    if (!target) return { text: "add_team_member needs bot_id.", isError: true };
    const r = await api("/api/internal/team/add", {
      method: "POST",
      body: JSON.stringify({ botId: BOT_ID, targetBotId: target }),
    });
    return { text: `Added that bot to "${(r.team as Json).name}".` };
  }
  if (name === "remove_team_member") {
    const target = String(args.bot_id ?? "").trim();
    if (!target) return { text: "remove_team_member needs bot_id.", isError: true };
    const r = await api("/api/internal/team/remove", {
      method: "POST",
      body: JSON.stringify({ botId: BOT_ID, targetBotId: target }),
    });
    return { text: `Removed that bot from "${(r.team as Json).name}".` };
  }
  if (name === "transfer_team_leadership") {
    const target = String(args.bot_id ?? "").trim();
    if (!target) return { text: "transfer_team_leadership needs bot_id.", isError: true };
    const r = await api("/api/internal/team/leader", {
      method: "POST",
      body: JSON.stringify({ botId: BOT_ID, targetBotId: target }),
    });
    return { text: `Leadership transferred in "${(r.team as Json).name}".` };
  }
  if (name === "leave_team") {
    const r = await api("/api/internal/team/leave", {
      method: "POST",
      body: JSON.stringify({ botId: BOT_ID }),
    });
    return { text: `You left "${(r.team as Json).name}".` };
  }
  if (name === "delegate_bot") {
    const toBotId = String(args.bot_id ?? "").trim();
    const message = String(args.message ?? "").trim();
    const reason = typeof args.reason === "string" ? args.reason.trim() : "";
    if (!toBotId || !message) return { text: "delegate_bot needs bot_id and message.", isError: true };
    const body: Record<string, unknown> = {
      fromBotId: BOT_ID,
      fromThreadId: THREAD_ID,
      toBotId,
      message,
      depth: DEPTH,
    };
    if (reason) body.reason = reason;
    const r = await api(`/api/internal/delegate-bot`, { method: "POST", body: JSON.stringify(body) });
    if (r.error) return { text: `Couldn't queue the delegation: ${r.error}`, isError: true };
    // Fire-and-forget by contract: the harness returns immediately, the
    // peer turn runs after our current turn finishes.
    return { text: typeof r.message === "string" ? r.message : "Delegation queued." };
  }
  return { text: `Unknown tool: ${name}`, isError: true };
}

async function handle(msg: Json) {
  const id = msg.id;
  const method = msg.method as string | undefined;
  if (!method) return;
  const params = (msg.params ?? {}) as Json;
  switch (method) {
    case "initialize":
      ok(id, {
        protocolVersion: (params.protocolVersion as string) ?? "2024-11-05",
        capabilities: { tools: {} },
        serverInfo: { name: "kodbot-agents", version: "0.1.0" },
      });
      return;
    case "notifications/initialized":
    case "notifications/cancelled":
      return;
    case "ping":
      ok(id, {});
      return;
    case "tools/list":
      ok(id, { tools: TOOLS });
      return;
    case "tools/call": {
      const name = params.name as string;
      if (!TOOLS.some((t) => t.name === name)) return rpcErr(id, -32602, `Unknown tool: ${name}`);
      try {
        const { text, isError } = await callTool(name, (params.arguments ?? {}) as Json);
        textResult(id, text, isError);
      } catch (e) {
        textResult(id, (e as Error).message, true);
      }
      return;
    }
    default:
      if (id !== undefined) rpcErr(id, -32601, `Method not found: ${method}`);
  }
}

const rl = readline.createInterface({ input: process.stdin, terminal: false });
rl.on("line", (line) => {
  const t = line.trim();
  if (!t) return;
  let msg: Json;
  try {
    msg = JSON.parse(t) as Json;
  } catch {
    return;
  }
  void handle(msg).catch((e) => {
    if (msg.id !== undefined) rpcErr(msg.id, -32603, (e as Error).message);
  });
});
rl.on("close", () => process.exit(0));
