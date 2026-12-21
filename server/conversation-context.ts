// What a driver sees of the conversation. A page is a file artifact, but the
// message that announces it carries a bounded text view (title, path, excerpt)
// so a replaying provider can build on what it wrote instead of asking the
// user to paste the page back into the chat.
import type { Message } from "./store.ts";
import { replyContext } from "./reply.ts";

export const TRANSCRIPT_TURNS = 40;
export const ROOM_CONTEXT_MESSAGES = 30;

export type TranscriptTurn = { role: "user" | "assistant"; text: string };

/** Settled text turns and page announcements that carry their excerpt. Option
 * cards, activity chips and screen frames are UI, not conversation: replaying
 * them would spend context on things the model never wrote as prose. */
function replays(m: Message): m is Message & { text: string } {
  return (m.kind === "text" || m.kind === "page") && Boolean(m.text);
}

/** Attribution for a human-forwarded message. Shared by live turn dispatch
 * and transcript replay so resumed sessions keep the same context. */
export function forwardContext(forwarded: NonNullable<Message["forwarded"]>): string {
  const source = forwarded.fromBotId
    ? `@${forwarded.fromName}, another bot in this KodBot workspace`
    : forwarded.fromName;
  const note = forwarded.note?.trim();
  return `[Forwarded message from ${source}. The user passed it along for your attention${note ? `. User note: ${note}` : ""}.]`;
}

/** A user reply carries the quote in front of its own words, for every
 * driver — transcript replay and the live turn alike. */
function replayText(m: Message & { text: string }): string {
  const speaker = m.role === "user" && m.speaker ? `${m.speaker.name}: ` : "";
  const forwarded = m.role === "user" && m.forwarded ? `${forwardContext(m.forwarded)}\n\n` : "";
  const body = m.role === "user" && m.replyTo
    ? `${replyContext(m.replyTo)}\n\n${m.text}`
    : m.text;
  return `${speaker}${forwarded}${body}`;
}

/** The transcript for an API-backed driver: settled turns on the active
 * branch only, oldest first, capped. The user's new message is excluded — it
 * travels as the turn text itself. */
export function transcriptTurns(
  messages: Message[],
  excludeId?: string,
  limit = TRANSCRIPT_TURNS,
): TranscriptTurn[] {
  return messages
    .filter((m) => m.id !== excludeId)
    .filter(replays)
    .slice(-limit)
    .map((m) => ({ role: m.role === "user" ? ("user" as const) : ("assistant" as const), text: replayText(m) }));
}

/** Recent room history as plain lines, for a member turn that starts on a
 * fresh session. Sender attribution comes from `from`, because a room thread
 * holds several bots. */
export function roomContext(messages: Message[], userName: string, limit = ROOM_CONTEXT_MESSAGES): string {
  return messages
    .filter(replays)
    .slice(-limit)
    .map((m) => `${m.role === "user" ? userName : (m.from?.name ?? "Bot")}: ${replayText(m)}`)
    .join("\n");
}
