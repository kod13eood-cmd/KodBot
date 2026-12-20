// Watchdog for dispatched turns.
//
// ask_bot has a 4-minute ceiling and room turns a 5-minute one, but the
// main 1:1 path had none: a wedged CLI (hung network call, dead MCP child,
// a provider that stops streaming without exiting) left its bot busy
// forever — composer locked, screen poller running — until an interrupt or
// an app restart. This watchdog watches ACTIVITY: a turn whose thread has
// emitted nothing at all for `stallMs` is wedged. A turn may legitimately
// run long while events keep flowing, so an optional `maxTurnMs` adds a
// hard ceiling on active time: continuous tool loops emit events forever
// and would otherwise never be stopped. Turns parked on a human approval
// are exempt from both clocks — waiting on a person is not a stall.
export interface WatchedTurn {
  threadId: string;
  botId: string;
  startedAt: number;
  lastEventAt: number;
  waitingOnHuman: boolean;
}

export interface TurnWatchdogOptions {
  stallMs: number;
  checkMs: number;
  /** Hard ceiling on active (non-waiting) wall-clock time for one turn.
   *  0/undefined disables it. */
  maxTurnMs?: number;
  /** Called once per stalled turn, after the entry is removed. */
  onStall: (turn: WatchedTurn) => void;
  /** Called once per turn past maxTurnMs, after the entry is removed. */
  onMaxTurn?: (turn: WatchedTurn) => void;
  now?: () => number;
}

export class TurnWatchdog {
  private turns = new Map<string, WatchedTurn>();
  private waitingSince = new Map<string, number>();
  private timer: ReturnType<typeof setInterval> | null = null;
  private opts: TurnWatchdogOptions;

  // a plain field assignment, not a parameter property — the server runs
  // under Node's type-stripping, which cannot transform the latter
  constructor(opts: TurnWatchdogOptions) {
    this.opts = opts;
  }

  private now(): number {
    return this.opts.now?.() ?? Date.now();
  }

  start(): void {
    if (this.timer) return;
    this.timer = setInterval(() => this.sweep(), this.opts.checkMs);
    // never hold the process open just to watch for stalls
    this.timer.unref?.();
  }

  stop(): void {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
    this.turns.clear();
    this.waitingSince.clear();
  }

  /** A turn was dispatched on this thread. */
  watch(threadId: string, botId: string): void {
    const at = this.now();
    this.turns.set(threadId, { threadId, botId, startedAt: at, lastEventAt: at, waitingOnHuman: false });
    this.waitingSince.delete(threadId);
  }

  /** Any provider event for the thread proves the turn is alive. */
  touch(threadId: string): void {
    const turn = this.turns.get(threadId);
    if (turn) turn.lastEventAt = this.now();
  }

  /** request.opened → true (a human is deciding; not a stall however long
   * they take); request.resolved → false (the clock restarts). Time spent
   * waiting is excluded from the hard-ceiling budget too. */
  setWaitingOnHuman(threadId: string, waiting: boolean): void {
    const turn = this.turns.get(threadId);
    if (!turn) return;
    const at = this.now();
    if (waiting && !turn.waitingOnHuman) {
      turn.waitingOnHuman = true;
      this.waitingSince.set(threadId, at);
    } else if (!waiting && turn.waitingOnHuman) {
      const since = this.waitingSince.get(threadId);
      if (since !== undefined) turn.startedAt += at - since;
      this.waitingSince.delete(threadId);
      turn.waitingOnHuman = false;
    }
    turn.lastEventAt = at;
  }

  /** The turn settled normally — stop watching it. */
  settle(threadId: string): void {
    this.turns.delete(threadId);
    this.waitingSince.delete(threadId);
  }

  watching(threadId: string): boolean {
    return this.turns.has(threadId);
  }

  /** Visible for tests; the interval calls this. */
  sweep(): void {
    const at = this.now();
    for (const turn of this.turns.values()) {
      if (turn.waitingOnHuman) continue;
      if (at - turn.lastEventAt >= this.opts.stallMs) {
        this.turns.delete(turn.threadId);
        this.waitingSince.delete(turn.threadId);
        this.opts.onStall(turn);
        continue;
      }
      if (
        this.opts.maxTurnMs &&
        this.opts.maxTurnMs > 0 &&
        at - turn.startedAt >= this.opts.maxTurnMs
      ) {
        this.turns.delete(turn.threadId);
        this.waitingSince.delete(turn.threadId);
        this.opts.onMaxTurn?.(turn);
      }
    }
  }
}
