// The allowlist.
//
// The proxy tests prove the app's own calls reach a real harness. These prove
// the other half, which no end-to-end test can: that everything else does
// not. The case worth caring about is the last one — a route nobody here has
// heard of is denied, because that is the property the whole file exists for
// and the one that quietly stopped being true once before.
import { describe, expect, it } from "vitest";

import { denyReason } from "../src/routes.ts";

const ask = (method: string, path: string, authenticated = true) =>
  denyReason({ method, path, authenticated });

const allowed = (method: string, path: string) => ask(method, path) === null;

describe("credentials", () => {
  it("lets an unpaired device pair, and do nothing else", () => {
    expect(ask("POST", "/api/pair", false)).toBeNull();
    expect(ask("GET", "/api/bots", false)?.status).toBe(401);
  });

  it("lets anyone curl liveness — it is the unauthenticated smoke test", () => {
    expect(ask("GET", "/api/health", false)).toBeNull();
    // the bypass is one method on one path, not a family
    expect(ask("POST", "/api/health", false)?.status).toBe(401);
    expect(ask("GET", "/api/healthz", false)?.status).toBe(401);
  });
});

describe("what the app may do", () => {
  // Every request the native mobile clients make. If one of these fails, a
  // screen on the phone is broken.
  const calls: Array<[string, string]> = [
    ["GET", "/api/health"],
    ["GET", "/api/config"],
    ["GET", "/api/events"],
    ["GET", "/api/instances"],
    ["GET", "/api/android/latest.json"],
    ["GET", "/api/android/apk"],
    ["POST", "/api/uploads"],
    ["GET", "/api/uploads/1712345-abcdef-voice-note.m4a"],
    ["POST", "/api/voice/transcribe"],
    ["GET", "/api/tts/voices"],
    ["POST", "/api/tts/prepare"],
    ["POST", "/api/tts/speak"],
    ["GET", "/api/bots"],
    ["POST", "/api/bots"],
    ["POST", "/api/bots/bot_123/messages"],
    ["PATCH", "/api/bots/bot_123/model"],
    ["PATCH", "/api/bots/bot_123/auto-model"],
    ["PATCH", "/api/bots/bot_123/profile"],
    ["POST", "/api/bots/bot_123/duplicate"],
    ["DELETE", "/api/bots/bot_123"],
    ["POST", "/api/bots/bot_123/interrupt"],
    ["POST", "/api/bots/bot_123/read"],
    ["POST", "/api/bots/bot_123/always-allow"],
    ["POST", "/api/bots/bot_123/messages/msg_2/edit"],
    ["POST", "/api/bots/bot_123/active-branch"],
    ["POST", "/api/bots/bot_123/tasks"],
    ["POST", "/api/bots/bot_123/tasks/th_1"],
    ["PATCH", "/api/bots/bot_123/tasks/th_1"],
    ["DELETE", "/api/bots/bot_123/tasks/th_1"],
    ["POST", "/api/bots/bot_123/computer/join"],
    ["GET", "/api/bots/bot_123/pages"],
    ["GET", "/api/bots/bot_123/pages/report.html"],
    ["GET", "/api/teams"],
    ["POST", "/api/teams"],
    ["PATCH", "/api/teams/team_1"],
    ["POST", "/api/teams/team_1/members"],
    ["DELETE", "/api/teams/team_1/members/bot_123"],
    ["POST", "/api/groups/room-1/messages"],
    ["POST", "/api/groups/room-1/read"],
    ["GET", "/api/threads/th_1/messages"],
    ["GET", "/api/threads/th_1/messages/msg_2/image"],
    ["POST", "/api/threads/th_1/messages/msg_2/reactions"],
    ["GET", "/api/threads/th_1/export"],
    ["POST", "/api/threads/th_1/respond"],
    ["GET", "/api/search"],
    ["GET", "/api/routines"],
    ["POST", "/api/routines"],
    ["PATCH", "/api/routines/rt_1"],
    ["DELETE", "/api/routines/rt_1"],
    ["POST", "/api/routines/rt_1/run"],
    ["POST", "/api/routine-runs/run_1/cancel"],
    ["POST", "/api/routine-runs/run_1/seen"],
    ["GET", "/api/jobs"],
    ["GET", "/api/usage/caps"],
    ["GET", "/api/about"],
    ["GET", "/api/listings/preview"],
    ["GET", "/api/listings/0123456789abcdef0123456789abcdef/image"],
  ];

  for (const [method, path] of calls) {
    it(`allows ${method} ${path}`, () => expect(ask(method, path)).toBeNull());
  }
});

describe("what it may not", () => {
  it("refuses host configuration, and says where it happens", () => {
    for (const [method, path] of [
      ["PUT", "/api/config"],
      ["PATCH", "/api/config"],
      ["GET", "/api/devices"],
      ["GET", "/api/companion"],
      ["POST", "/api/local-computer/start"],
      ["POST", "/api/webhooks"],
      ["POST", "/api/webhooks/wh_1/rotate"],
      ["GET", "/api/connectors"],
      ["DELETE", "/api/connectors/gmail"],
      ["POST", "/api/teams/import"],
      ["DELETE", "/api/teams/team_1"],
      ["POST", "/api/teams/team_1/room"],
    ] as Array<[string, string]>) {
      const denial = ask(method, path);
      expect(denial?.status, `${method} ${path}`).toBe(403);
      expect(denial?.error, `${method} ${path}`).toMatch(/on your computer/);
    }
  });

  it("denies the peer-agent endpoints exist at all", () => {
    expect(ask("GET", "/api/internal/peers")?.status).toBe(404);
    expect(ask("POST", "/api/internal/ask-bot")?.status).toBe(404);
  });

  it("does not serve the desktop UI", () => {
    expect(ask("GET", "/")?.status).toBe(404);
    expect(ask("GET", "/index.html")?.status).toBe(404);
  });

  it("opens only a fresh cloud viewer, not the cloud computer control API", () => {
    expect(allowed("POST", "/api/bots/bot_123/computer/join")).toBe(true);
    expect(allowed("GET", "/api/bots/bot_123/computer")).toBe(false);
    expect(allowed("POST", "/api/bots/bot_123/computer/provision")).toBe(false);
    expect(allowed("POST", "/api/bots/bot_123/computer/sleep")).toBe(false);
    expect(allowed("POST", "/api/bots/bot_123/computer/exec")).toBe(false);
    expect(allowed("POST", "/api/bots/bot_123/computer/screenshot")).toBe(false);
  });

  // The method is part of the allowance, not decoration: the narrow bot-menu
  // routes are allowed, while the general bot PATCH stays closed.
  it("allows a path only for the methods it was allowed for", () => {
    expect(allowed("GET", "/api/bots")).toBe(true);
    expect(allowed("DELETE", "/api/bots/bot_123")).toBe(true);
    expect(allowed("PATCH", "/api/bots/bot_123/profile")).toBe(true);
    expect(allowed("POST", "/api/bots/bot_123/duplicate")).toBe(true);
    expect(allowed("PATCH", "/api/bots/bot_123/model")).toBe(true);
    expect(allowed("PATCH", "/api/bots/bot_123/auto-model")).toBe(true);
    expect(allowed("POST", "/api/threads/th_1/messages")).toBe(false);
    expect(allowed("GET", "/api/groups/room-1")).toBe(false);
    expect(allowed("PATCH", "/api/bots/bot_123")).toBe(false);
    expect(allowed("PATCH", "/api/bots/bot_123/model/autoApprove")).toBe(false);
    expect(allowed("PATCH", "/api/groups/room-1")).toBe(false);
    // pages are read-only from the phone, even though the GETs are allowed
    expect(allowed("PUT", "/api/bots/bot_123/pages/report.html")).toBe(false);
    expect(allowed("DELETE", "/api/bots/bot_123/pages/report.html")).toBe(false);
    expect(allowed("POST", "/api/bots/bot_123/pages")).toBe(false);
  });

  // Patterns are anchored, so a path that merely starts right is still a
  // path nobody allowed.
  it("is not fooled by a prefix", () => {
    expect(allowed("GET", "/api/bots/bot_123/computer")).toBe(false);
    expect(allowed("GET", "/api/botsandthensome")).toBe(false);
    expect(allowed("GET", "/api/events/all")).toBe(false);
    expect(allowed("GET", "/api/threads/th_1/messages/msg_2/image/../../../config")).toBe(false);
    expect(allowed("GET", "/api/bots%2f..%2fwebhooks")).toBe(false);
  });

  // The one that matters. Upstream adds routes on its own schedule, and the
  // sidecar must not carry them to a phone because nobody wrote a rule
  // against a thing that did not exist yet.
  it("denies a route it has never heard of", () => {
    for (const path of [
      "/api/whatever-ships-next",
      "/api/bots/bot_123/some-new-verb",
      "/api/secrets",
    ]) {
      expect(allowed("GET", path), path).toBe(false);
      expect(allowed("POST", path), path).toBe(false);
      expect(allowed("DELETE", path), path).toBe(false);
    }
  });
});
