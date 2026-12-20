import { createHash } from "node:crypto";
import { createServer, type Server } from "node:http";
import { mkdtempSync, rmSync } from "node:fs";
import { connect, type Socket } from "node:net";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";

import { AuthService } from "./auth.ts";
import { loadGatewayConfig, type GatewayConfig } from "./config.ts";
import type { HarnessManager } from "./harness.ts";
import { createGatewayServer } from "./server.ts";
import { GatewayStore } from "./store.ts";

let root = "";
let config: GatewayConfig;
let store: GatewayStore;
let auth: AuthService;
let gateway: Server;
let upstream: Server;
let base = "";
let upstreamPort = 0;

beforeEach(async () => {
  root = mkdtempSync(join(tmpdir(), "kodbot-gateway-proxy-"));
  config = loadGatewayConfig({
    ...process.env,
    OC_GATEWAY_DATA_DIR: join(root, "control"),
    OC_GATEWAY_TENANTS_DIR: join(root, "tenants"),
    OC_GATEWAY_OWNER_DATA_DIR: join(root, "owner"),
    OC_GATEWAY_BOOTSTRAP: "1",
    OC_GATEWAY_PUBLIC_ORIGIN: "http://127.0.0.1:0",
  });
  store = new GatewayStore(config.dataDir);
  auth = new AuthService(store, config);

  upstream = createServer((req, res) => {
    if (req.url === "/api/events") {
      res.writeHead(200, { "content-type": "text/event-stream", "cache-control": "no-cache" });
      res.write("data: hello\n\n");
      setTimeout(() => res.end(), 30);
      return;
    }
    res.writeHead(200, { "content-type": "application/json" });
    res.end(JSON.stringify({
      path: req.url,
      method: req.method,
      host: req.headers.host,
      cookie: req.headers.cookie ?? null,
      authorization: req.headers.authorization ?? null,
      origin: req.headers.origin ?? null,
    }));
  });
  await new Promise<void>((resolve) => upstream.listen(0, "127.0.0.1", resolve));
  const address = upstream.address();
  if (!address || typeof address === "string") throw new Error("no upstream port");
  upstreamPort = address.port;

  upstream.on("upgrade", (req, socket) => {
    const key = String(req.headers["sec-websocket-key"] ?? "");
    const accept = createHash("sha1")
      .update(`${key}258EAFA5-E914-47DA-95CA-C5AB0DC85B11`)
      .digest("base64");
    socket.write(
      [
        "HTTP/1.1 101 Switching Protocols",
        "Upgrade: websocket",
        "Connection: Upgrade",
        `Sec-WebSocket-Accept: ${accept}`,
        `x-seen-path: ${req.url ?? ""}`,
        `x-seen-host: ${req.headers.host ?? ""}`,
        `x-seen-cookie: ${req.headers.cookie ? "present" : "none"}`,
        `x-seen-origin: ${req.headers.origin ? "present" : "none"}`,
        `x-seen-connection: ${req.headers.connection ?? "none"}`,
        "",
        "",
      ].join("\r\n"),
    );
    socket.on("data", (chunk) => socket.write(chunk));
    socket.on("error", () => socket.destroy());
    socket.on("end", () => socket.destroy());
    socket.on("close", () => socket.destroy());
  });

  const harnesses = {
    ensure: async () => ({ userId: "test", port: upstreamPort, child: null, startedAt: 0 }),
  } as unknown as HarnessManager;
  gateway = createGatewayServer({ config, store, auth, harnesses, serveStatic: false });
  await new Promise<void>((resolve) => gateway.listen(0, "127.0.0.1", resolve));
  const gatewayAddress = gateway.address();
  if (!gatewayAddress || typeof gatewayAddress === "string") throw new Error("no gateway port");
  base = `http://127.0.0.1:${gatewayAddress.port}`;
});

afterEach(async () => {
  await new Promise<void>((resolve) => gateway.close(() => resolve()));
  await new Promise<void>((resolve) => upstream.close(() => resolve()));
  store.close();
  rmSync(root, { recursive: true, force: true });
});

async function ownerToken() {
  const issued = await auth.register({ email: "owner@example.com", password: "correct horse battery" });
  return issued.token;
}

describe("authenticated tenant proxy", () => {
  it("forwards a session request without leaking the gateway cookie or bearer", async () => {
    const token = await ownerToken();
    const response = await fetch(`${base}/api/bots`, {
      headers: { authorization: `Bearer ${token}`, cookie: "kodbot_session=should-not-leak", origin: "http://127.0.0.1:9999" },
    });
    expect(response.status).toBe(200);
    const body = await response.json();
    expect(body.path).toBe("/api/bots");
    expect(body.cookie).toBeNull();
    expect(body.authorization).toBeNull();
    expect(body.origin).toBeNull();
    expect(body.host).toBe(`127.0.0.1:${upstreamPort}`);
  });

  it("streams SSE through the gateway", async () => {
    const token = await ownerToken();
    const response = await fetch(`${base}/api/events`, {
      headers: { authorization: `Bearer ${token}` },
    });
    expect(response.status).toBe(200);
    expect(await response.text()).toContain("data: hello");
  });

  it("lets a device reach an allowlisted route but not host settings", async () => {
    const owner = await auth.register({ email: "owner@example.com", password: "correct horse battery" });
    const pairing = auth.openPairing(owner.user.id);
    const device = auth.redeemPairing(pairing.token, "Phone");

    const fleet = await fetch(`${base}/api/bots`, {
      headers: { authorization: `Bearer ${device.token}` },
    });
    expect(fleet.status).toBe(200);

    const configWrite = await fetch(`${base}/api/config`, {
      method: "PUT",
      headers: { authorization: `Bearer ${device.token}`, "content-type": "application/json" },
      body: "{}",
    });
    expect(configWrite.status).toBe(403);

    const authRoute = await fetch(`${base}/api/auth/me`, {
      headers: { authorization: `Bearer ${device.token}` },
    });
    expect(authRoute.status).toBe(401);
  });

  it("refuses anonymous API calls even when a harness exists", async () => {
    const response = await fetch(`${base}/api/bots`);
    expect(response.status).toBe(401);
  });
});

/** Minimal raw WebSocket handshake against the gateway; the upstream in this
 * test only needs HTTP/1.1 upgrade framing, not RFC 6455 data framing. */
function upgradeGateway(
  path: string,
  headers: Record<string, string>,
  opts: { payload?: string } = {},
): Promise<{ status: number; head: string; echo?: string }> {
  return new Promise((resolve, reject) => {
    const url = new URL(base);
    const key = Buffer.from("0123456789abcdef").toString("base64");
    const lines = [
      `GET ${path} HTTP/1.1`,
      `Host: ${headers.Host ?? url.host}`,
      "Connection: Upgrade",
      "Upgrade: websocket",
      `Sec-WebSocket-Key: ${key}`,
      "Sec-WebSocket-Version: 13",
      ...Object.entries(headers)
        .filter(([name]) => name.toLowerCase() !== "host")
        .map(([name, value]) => `${name}: ${value}`),
      "",
      "",
    ];
    const socket: Socket = connect(Number(url.port), url.hostname, () => socket.write(lines.join("\r\n")));
    let buf = Buffer.alloc(0);
    let headDone = false;
    let responseHead = "";
    let status = 0;
    let payloadSent = false;
    let settled = false;
    const finish = () => {
      if (settled) return;
      settled = true;
      socket.destroy();
      resolve({ status, head: responseHead, ...(payloadSent ? { echo: buf.toString() } : {}) });
    };
    socket.on("data", (chunk) => {
      buf = Buffer.concat([buf, chunk]);
      if (!headDone) {
        const at = buf.indexOf("\r\n\r\n");
        if (at < 0) return;
        headDone = true;
        responseHead = buf.subarray(0, at).toString();
        buf = buf.subarray(at + 4);
        status = Number(responseHead.split(" ")[1]);
        if (status === 101 && opts.payload) {
          payloadSent = true;
          socket.write(opts.payload);
          if (buf.toString().includes(opts.payload)) finish();
        } else {
          finish();
        }
      } else if (opts.payload && buf.toString().includes(opts.payload)) {
        finish();
      }
    });
    socket.on("error", reject);
    socket.setTimeout(4_000, () => {
      socket.destroy();
      reject(new Error("upgrade timed out"));
    });
  });
}

describe("gateway WebSocket upgrade proxy", () => {
  it("tunnels an authenticated viewer upgrade and strips gateway credentials", async () => {
    const token = await ownerToken();
    const result = await upgradeGateway(
      "/api/local-computer/viewer/websockify",
      {
        Cookie: `kodbot_session=${encodeURIComponent(token)}`,
        Origin: base,
        "X-Forwarded-For": "203.0.113.9",
      },
      { payload: "ping-pong" },
    );
    expect(result.status).toBe(101);
    expect(result.head).toMatch(/^Upgrade: websocket$/im);
    expect(result.head).toMatch(/^Connection: Upgrade$/im);
    expect(result.head).toMatch(/^Sec-WebSocket-Accept: /im);
    expect(result.head).toMatch(/^x-seen-path: \/api\/local-computer\/viewer\/websockify$/im);
    expect(result.head).toMatch(new RegExp(`^x-seen-host: 127\\.0\\.0\\.1:${upstreamPort}$`, "im"));
    expect(result.head).toMatch(/^x-seen-cookie: none$/im);
    expect(result.head).toMatch(/^x-seen-origin: none$/im);
    expect(result.head).toMatch(/^x-seen-connection: Upgrade$/im);
    expect(result.echo).toContain("ping-pong");
  });

  it("rejects anonymous viewer upgrades", async () => {
    const result = await upgradeGateway("/api/local-computer/viewer/websockify", {});
    expect(result.status).toBe(401);
    expect(result.head).toContain("Unauthorized");
  });

  it("rejects disallowed origins and hosts before proxying", async () => {
    const token = await ownerToken();
    const badOrigin = await upgradeGateway("/api/local-computer/viewer/websockify", {
      Cookie: `kodbot_session=${encodeURIComponent(token)}`,
      Origin: "http://evil.example",
    });
    expect(badOrigin.status).toBe(403);

    const badHost = await upgradeGateway("/api/local-computer/viewer/websockify", {
      Host: "evil.example",
      Cookie: `kodbot_session=${encodeURIComponent(token)}`,
      Origin: base,
    });
    expect(badHost.status).toBe(403);
  });

  it("only forwards the Local VM viewer upgrade path", async () => {
    const token = await ownerToken();
    const result = await upgradeGateway("/api/events", {
      Cookie: `kodbot_session=${encodeURIComponent(token)}`,
      Origin: base,
    });
    expect(result.status).toBe(404);
  });
});
