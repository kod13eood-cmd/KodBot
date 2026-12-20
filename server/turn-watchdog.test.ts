// Stall-watchdog contract: activity keeps a turn alive indefinitely, human
// approvals pause the clock, silence past the ceiling stalls exactly once.
import { describe, expect, it } from "vitest";

import { TurnWatchdog, type WatchedTurn } from "./turn-watchdog.ts";

const STALL = 10_000;

function rig(opts: { maxTurnMs?: number } = {}) {
  let now = 0;
  const stalls: WatchedTurn[] = [];
  const maxed: WatchedTurn[] = [];
  const dog = new TurnWatchdog({
    stallMs: STALL,
    checkMs: 60_000,
    maxTurnMs: opts.maxTurnMs,
    onStall: (turn) => stalls.push(turn),
    onMaxTurn: (turn) => maxed.push(turn),
    now: () => now,
  });
  return { dog, stalls, maxed, tick: (ms: number) => (now += ms) };
}

describe("TurnWatchdog", () => {
  it("stalls a silent turn once, and only once", () => {
    const { dog, stalls, tick } = rig();
    dog.watch("t1", "bot1");
    tick(STALL - 1);
    dog.sweep();
    expect(stalls).toHaveLength(0);
    tick(2);
    dog.sweep();
    expect(stalls).toEqual([expect.objectContaining({ threadId: "t1", botId: "bot1" })]);
    dog.sweep();
    expect(stalls).toHaveLength(1);
    expect(dog.watching("t1")).toBe(false);
  });

  it("any event on the thread resets the clock", () => {
    const { dog, stalls, tick } = rig();
    dog.watch("t1", "bot1");
    for (let i = 0; i < 10; i++) {
      tick(STALL - 1);
      dog.touch("t1");
    }
    dog.sweep();
    expect(stalls).toHaveLength(0);
  });

  it("never stalls a turn waiting on a human, however long they take", () => {
    const { dog, stalls, tick } = rig();
    dog.watch("t1", "bot1");
    dog.setWaitingOnHuman("t1", true);
    tick(STALL * 100);
    dog.sweep();
    expect(stalls).toHaveLength(0);
    // the answer restarts the clock rather than inheriting the wait
    dog.setWaitingOnHuman("t1", false);
    tick(STALL - 1);
    dog.sweep();
    expect(stalls).toHaveLength(0);
    tick(2);
    dog.sweep();
    expect(stalls).toHaveLength(1);
  });

  it("a settled turn is forgotten", () => {
    const { dog, stalls, tick } = rig();
    dog.watch("t1", "bot1");
    dog.settle("t1");
    tick(STALL * 2);
    dog.sweep();
    expect(stalls).toHaveLength(0);
  });

  it("caps a turn that keeps emitting events past the hard ceiling", () => {
    const MAX = STALL * 5;
    const { dog, stalls, maxed, tick } = rig({ maxTurnMs: MAX });
    dog.watch("t1", "bot1");
    // Stay active: every tick is shorter than the stall window.
    for (let elapsed = 0; elapsed < MAX - STALL / 2; elapsed += STALL / 2) {
      tick(STALL / 2);
      dog.touch("t1");
      dog.sweep();
    }
    expect(stalls).toHaveLength(0);
    expect(maxed).toHaveLength(0);
    tick(STALL / 2);
    dog.touch("t1");
    dog.sweep();
    expect(stalls).toHaveLength(0);
    expect(maxed).toEqual([expect.objectContaining({ threadId: "t1", botId: "bot1" })]);
    expect(dog.watching("t1")).toBe(false);
    dog.sweep();
    expect(maxed).toHaveLength(1);
  });

  it("excludes time spent waiting on a human from the hard ceiling", () => {
    const MAX = STALL * 5;
    const { dog, maxed, tick } = rig({ maxTurnMs: MAX });
    dog.watch("t1", "bot1");
    tick(STALL);
    dog.touch("t1");
    dog.setWaitingOnHuman("t1", true);
    tick(MAX * 10);
    dog.sweep();
    expect(maxed).toHaveLength(0);
    dog.setWaitingOnHuman("t1", false);
    // The wait was excluded, so the active budget continues from where it was.
    tick(MAX - STALL - 1);
    dog.touch("t1");
    dog.sweep();
    expect(maxed).toHaveLength(0);
    tick(2);
    dog.touch("t1");
    dog.sweep();
    expect(maxed).toEqual([expect.objectContaining({ threadId: "t1", botId: "bot1" })]);
  });

  it("re-watching a thread replaces the previous turn", () => {
    const { dog, stalls, tick } = rig();
    dog.watch("t1", "bot1");
    tick(STALL - 1);
    dog.watch("t1", "bot2");
    tick(2);
    dog.sweep();
    expect(stalls).toHaveLength(0);
    tick(STALL);
    dog.sweep();
    expect(stalls).toEqual([expect.objectContaining({ botId: "bot2" })]);
  });
});
