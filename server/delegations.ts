// Async peer handoff (delegate_bot).
//
// A bot that finishes one task can hand the NEXT task to a peer without
// blocking its own turn — the source bot's turn.completed fires after it
// settles, and the queued delegation runs then. The peer gets a fresh
// depth-1 turn (depth cap still blocks A→B→C chains, see index.ts).
//
// Visiblity rides on the same comms-visibility helpers ask_bot uses
// (channel mirror + 1:1 chips) so a delegated exchange looks like an
// exchanged one. The optional approval gate (A2) is checked at drain
// time, never at queue time, because the user might have just turned
// approvePeerComms on between queueing and draining.

import { readFileSync } from "node:fs";
import { join } from "node:path";

import { writeFileAtomic } from "./atomic.ts";
import { getOrCreateChannel, mirrorExchange, type CommsBus } from "./comms-visibility.ts";
import { DATA_DIR } from "./config.ts";
import { newId } from "./contracts.ts";
import { requestPeerApproval, type ApprovalBus } from "./peer-approval.ts";
import type { BotRecord, GroupRecord, Store } from "./store.ts";

/** How long a delegated task waits for a busy peer before cancelling.
 * Delegation is the async path for long-running teammates; refusing on the
 * first busy snapshot made ordinary teamwork fail whenever the peer happened
 * to be mid-turn. */
const DELEGATION_BUSY_WAIT_MS = Math.max(1_000, Number(process.env.OC_DELEGATION_WAIT_MS) || 15 * 60_000);

function waitForBotIdle(
  store: Store,
  botId: string,
  timeoutMs: number,
): Promise<"idle" | "gone" | "timeout"> {
  const check = (): "idle" | "gone" | null => {
    const bot = store.bot(botId);
    if (!bot) return "gone";
    return bot.busy ? null : "idle";
  };
  const immediate = check();
  if (immediate) return Promise.resolve(immediate);
  return new Promise((resolve) => {
    let settled = false;
    let timer: ReturnType<typeof setTimeout> | null = null;
    let unsub = () => {};
    const finish = (value: "idle" | "gone" | "timeout") => {
      if (settled) return;
      settled = true;
      if (timer) clearTimeout(timer);
      unsub();
      resolve(value);
    };
    unsub = store.onChange((change) => {
      if ((change.type === "bot" || change.type === "bot.deleted") && change.botId === botId) {
        const state = check();
        if (state) finish(state);
      }
    });
    timer = setTimeout(() => finish(check() ?? "timeout"), timeoutMs);
    timer.unref?.();
  });
}

export interface DelegationItem {
  toBotId: string;
  message: string;
  reason?: string;
  /** The source bot's comms depth (0 for a user-initiated turn). The
   * delegated-to bot runs at `depth + 1`, which equals MAX_COMMS_DEPTH
   * (= 1) for a user turn — so the peer has no agents integration, and
   * recursive delegation is structurally impossible. */
  depth: number;
}

interface PendingDelegationItem extends DelegationItem {
  /** Stable acknowledgement key for crash-safe removal from the queue. */
  id: string;
}

export type QueueResult = "ok" | "no_target" | "self" | "too_deep" | "too_many";

export type QueuedDelegation = DelegationItem & { id: string };

/** Optional sink for the Activity projection. Delegation logic stays
 * independent of persistence and HTTP; the server wires this to
 * DelegationJobStore, tests leave it out. */
export interface DelegationObserver {
  queued(item: QueuedDelegation, from: BotRecord, target: BotRecord, sourceThreadId: string): void;
  /** The drain is about to run this snapshot. A team leader can use it to
   * group the replies that follow into one collecting turn. */
  batchStarted?(sourceThreadId: string, from: BotRecord, items: QueuedDelegation[]): void;
  finished(
    itemId: string,
    status: "completed" | "failed" | "cancelled",
    result?: string,
    error?: string,
  ): void;
}

/** Per source-thread queue. Persisted to delegations.json on every change
 * and reloaded at boot: a handoff queued right before a restart runs after
 * it. (Provider PERMISSIONS still die with the process — nobody can answer
 * for an unattended bot — but queued work is not a permission; the target
 * and approvePeerComms are re-checked at drain time as always.) */
const pendingDelegations = new Map<string, PendingDelegationItem[]>();
const drainingThreads = new Set<string>();
const DELEGATIONS_FILE = join(DATA_DIR, "delegations.json");

function savePending(): void {
  try {
    writeFileAtomic(DELEGATIONS_FILE, JSON.stringify(Object.fromEntries(pendingDelegations), null, 2), { mode: 0o600 });
  } catch (error) {
    console.error("delegations: could not persist queue", error);
  }
}

/** Load what a previous process left queued. Missing or corrupt → empty. */
export function _loadPending(): void {
  pendingDelegations.clear();
  try {
    const raw = JSON.parse(readFileSync(DELEGATIONS_FILE, "utf8")) as Record<string, unknown>;
    for (const [threadId, list] of Object.entries(raw)) {
      if (!Array.isArray(list)) continue;
      const items = list.flatMap((value): PendingDelegationItem[] => {
        if (!value || typeof value !== "object") return [];
        const item = value as Partial<PendingDelegationItem>;
        if (
          typeof item.toBotId !== "string" ||
          typeof item.message !== "string" ||
          !Number.isFinite(item.depth)
        ) return [];
        return [{
          id: typeof item.id === "string" && item.id ? item.id : newId(),
          toBotId: item.toBotId,
          message: item.message,
          ...(typeof item.reason === "string" ? { reason: item.reason } : {}),
          depth: Math.max(0, Math.trunc(item.depth!)),
        }];
      });
      if (items.length) pendingDelegations.set(threadId, items);
    }
  } catch {
    /* fresh install, or unreadable — start empty */
  }
}

/** Source threads with something queued — what a boot drain iterates. */
export function pendingThreads(): string[] {
  return [...pendingDelegations.keys()];
}

/** How many handoffs one turn may queue. Small on purpose: this is the only
 * thing standing between a confused bot and a fan-out of real turns. */
const MAX_QUEUED_PER_THREAD = 4;

/** Validate and enqueue a delegation. Pushes a "Delegated to @B: reason"
 * chip to the source thread so the user can see what was queued. */
export function queueDelegation(
  bus: CommsBus,
  from: BotRecord,
  item: DelegationItem,
  maxDepth: number,
  sourceThreadId = from.threadId,
  observer?: DelegationObserver,
): QueueResult {
  if (item.toBotId === from.id) return "self";
  if (item.depth >= maxDepth) return "too_deep";
  const target = bus.store.bot(item.toBotId);
  if (!target) return "no_target";
  const list = pendingDelegations.get(sourceThreadId) ?? [];
  // Async handoff removes the backpressure that ask_bot got for free by
  // making the caller wait. Without a cap, one turn can queue unboundedly
  // and fan out into as many real turns on the next settle.
  if (list.length >= MAX_QUEUED_PER_THREAD) return "too_many";
  const queued: PendingDelegationItem = { ...item, id: newId() };
  list.push(queued);
  pendingDelegations.set(sourceThreadId, list);
  savePending();
  observer?.queued({ ...queued }, from, target, sourceThreadId);
  const label = `Delegated to @${target.name}${item.reason ? `: ${item.reason}` : ""}`;
  bus.store.appendMessage(sourceThreadId, {
    role: "bot",
    kind: "activity",
    tool: { name: label },
  });
  return "ok";
}

/** Drain queued delegations for a source thread (called on its
 * turn.completed). Each item is processed independently: a deny, a busy
 * target, or an error in one does not stop the rest. The actual start
 * of the target turn is delegated to `runTarget` so delegations.ts
 * stays free of harness-level concerns (commsDepth is the only thing
 * the caller needs). */
export function drainDelegations(
  bus: CommsBus,
  approvalBus: ApprovalBus,
  threadId: string,
  runTarget: (
    toBotId: string,
    message: string,
    commsDepth: number,
    sourceThreadId: string,
    channel?: GroupRecord,
    jobId?: string,
  ) => void | Promise<void>,
  observer?: DelegationObserver,
  options: { busyWaitMs?: number } = {},
): void {
  if (drainingThreads.has(threadId)) return;
  const list = pendingDelegations.get(threadId);
  if (!list?.length) return;
  const from = bus.store.botByThread(threadId);
  if (!from) {
    pendingDelegations.delete(threadId);
    savePending();
    return;
  }
  const snapshot = [...list];
  drainingThreads.add(threadId);
  observer?.batchStarted?.(threadId, from, snapshot);
  void (async () => {
    for (const item of snapshot) {
      try {
        await processOne(bus, approvalBus, from, threadId, item, runTarget, observer, options.busyWaitMs);
      } catch (error) {
        const why = error instanceof Error ? error.message : String(error);
        try {
          bus.store.appendMessage(threadId, {
            role: "bot",
            kind: "activity",
            tool: { name: `error: delegation failed — ${why.slice(0, 120)}`, ok: false },
          });
        } catch (reportError) {
          console.error("delegation failed and could not be reported", reportError);
        }
      } finally {
        acknowledgeDelegation(threadId, item.id);
      }
    }
  })().finally(() => {
    drainingThreads.delete(threadId);
    // A later turn may have queued and settled while this thread was
    // waiting for approval. Its items were not in our snapshot, so start a
    // fresh drain instead of leaving them parked until another restart.
    if (pendingDelegations.get(threadId)?.length) {
      drainDelegations(bus, approvalBus, threadId, runTarget, observer, options);
    }
  });
}

/** Remove one terminal handoff only after approval/dispatch has settled. */
function acknowledgeDelegation(threadId: string, itemId: string): void {
  const current = pendingDelegations.get(threadId);
  if (!current) return;
  const remaining = current.filter((item) => item.id !== itemId);
  if (remaining.length) pendingDelegations.set(threadId, remaining);
  else pendingDelegations.delete(threadId);
  savePending();
}

/** Drop a thread's queued handoffs without running them, telling the user
 * they were dropped. Used when the queueing turn failed or was interrupted. */
export function discardDelegations(bus: CommsBus, threadId: string, observer?: DelegationObserver): void {
  const list = pendingDelegations.get(threadId);
  if (!list?.length) return;
  pendingDelegations.delete(threadId);
  savePending();
  for (const item of list) {
    observer?.finished(item.id, "cancelled", undefined, "the turn did not finish");
  }
  const from = bus.store.botByThread(threadId);
  if (!from) return;
  bus.store.appendMessage(threadId, {
    role: "bot",
    kind: "activity",
    tool: { name: `${list.length} queued delegation${list.length > 1 ? "s" : ""} dropped — the turn did not finish`, ok: false },
  });
}

async function processOne(
  bus: CommsBus,
  approvalBus: ApprovalBus,
  from: BotRecord,
  sourceThreadId: string,
  item: PendingDelegationItem,
  runTarget: (
    toBotId: string,
    message: string,
    commsDepth: number,
    sourceThreadId: string,
    channel?: GroupRecord,
    jobId?: string,
  ) => void | Promise<void>,
  observer?: DelegationObserver,
  busyWaitMs = DELEGATION_BUSY_WAIT_MS,
): Promise<void> {
  let sender = from;
  let target = bus.store.bot(item.toBotId);
  if (!target) {
    observer?.finished(item.id, "failed", undefined, "no such bot");
    bus.store.appendMessage(sourceThreadId, {
      role: "bot",
      kind: "activity",
      tool: { name: `error: delegation to ${item.toBotId} failed — no such bot`, ok: false },
    });
    return;
  }
  if (sender.approvePeerComms) {
    const verdict = await requestPeerApproval(
      approvalBus,
      sender,
      target,
      item.message,
      "delegate_bot",
      sourceThreadId,
    );
    if (verdict !== "allow") {
      observer?.finished(item.id, "cancelled", undefined, "delegation denied by user");
      bus.store.appendMessage(sourceThreadId, {
        role: "bot",
        kind: "activity",
        tool: { name: `Delegation to @${target.name} denied by user`, ok: false },
      });
      return;
    }
    // The approval could have been sitting for a long time. Everything
    // checked above is a stale snapshot now: re-read both bots and re-check
    // existence before proceeding (busy is handled by the wait below).
    const current = bus.store.bot(item.toBotId);
    const currentSender = bus.store.bot(from.id);
    if (!current || !currentSender || !bus.store.taskByThread(currentSender.id, sourceThreadId)) {
      observer?.finished(item.id, "cancelled", undefined, "the source task was removed");
      return;
    }
    sender = currentSender;
    target = current;
  }
  if (target.busy) {
    bus.store.appendMessage(sourceThreadId, {
      role: "bot",
      kind: "activity",
      tool: { name: `Waiting for @${target.name} to finish before running the delegated work` },
    });
    const availability = await waitForBotIdle(bus.store, target.id, busyWaitMs);
    if (availability === "gone") {
      observer?.finished(item.id, "failed", undefined, "no such bot");
      bus.store.appendMessage(sourceThreadId, {
        role: "bot",
        kind: "activity",
        tool: { name: `error: delegation to @${target.name} failed — no such bot`, ok: false },
      });
      return;
    }
    if (availability !== "idle") {
      observer?.finished(item.id, "cancelled", undefined, `@${target.name} is still busy`);
      bus.store.appendMessage(sourceThreadId, {
        role: "bot",
        kind: "activity",
        tool: { name: `Delegation to @${target.name} canceled — @${target.name} is still busy`, ok: false },
      });
      return;
    }
    const refreshedTarget = bus.store.bot(target.id);
    const refreshedSender = bus.store.bot(sender.id);
    if (!refreshedTarget || !refreshedSender || !bus.store.taskByThread(refreshedSender.id, sourceThreadId)) {
      observer?.finished(item.id, "cancelled", undefined, "the source task was removed");
      return;
    }
    if (refreshedTarget.busy) {
      observer?.finished(item.id, "cancelled", undefined, `@${refreshedTarget.name} is still busy`);
      bus.store.appendMessage(sourceThreadId, {
        role: "bot",
        kind: "activity",
        tool: { name: `Delegation to @${refreshedTarget.name} canceled — @${refreshedTarget.name} is still busy`, ok: false },
      });
      return;
    }
    sender = refreshedSender;
    target = refreshedTarget;
  }
  const channel = getOrCreateChannel(bus.store, sender, target);
  mirrorExchange(bus, sender, target, item.message, channel, sourceThreadId);
  const reasonLine = item.reason ? `\n\n[Reason: ${item.reason}]` : "";
  const prefixed = `[Delegated by @${sender.name}, another bot in this KodBot workspace. Do the work and reply directly; your final reply is delivered to @${sender.name} and the shared channel automatically — do not call ask_bot to reply.]\n\n${item.message}${reasonLine}`;
  try {
    await runTarget(item.toBotId, prefixed, item.depth + 1, sourceThreadId, channel, item.id);
  } catch (error) {
    observer?.finished(
      item.id,
      "failed",
      undefined,
      error instanceof Error ? error.message : String(error),
    );
    throw error;
  }
}

/** Test helper: how many items remain queued for a thread. */
export function _pendingCount(threadId: string): number {
  return pendingDelegations.get(threadId)?.length ?? 0;
}

/** Test helper: forget the in-memory queue (a simulated restart). */
export function _resetPending(): void {
  pendingDelegations.clear();
  drainingThreads.clear();
}
