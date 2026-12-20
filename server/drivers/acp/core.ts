// Generic ACP (Agent Client Protocol) driver core — one JSON-RPC-2.0-over-
// stdio session runtime that every ACP CLI harness (Grok Build, Gemini CLI,
// …) rides. Modeled on t3code's AcpSessionRuntime + per-agent AcpSupport
// split: the protocol mechanics live here, the per-harness quirks (spawn
// argv, auth method, model catalog, sign-in check) live in a small support
// object. Adding a harness = write server/drivers/acp/<name>.ts.
//
// ACP has no `turn/completed` notification: the `session/prompt` RPC *result*
// is the completion signal (it carries stopReason + usage). Permission
// requests arrive as server→client `session/request_permission` and surface
// as canonical request.opened events, answered fail-closed (nothing approved
// unless the agent explicitly offered an `allow`-kind option — option ORDER
// is never a security contract). session/load REPLAYS history as ordinary
// session/update notifications, so updates are double-gated: nothing emits
// before the prompt is sent, and `_meta.isReplay` updates are dropped.
import { homedir } from "node:os";

import { describeSpawnFailure, execCli, killCliTree, spawnCli } from "../../procs.ts";
import { resolveApprovalTimeoutMs } from "../approval-timeout.ts";
import { userPrompt } from "../../prompt-once.ts";
import { ACP_WARM_MAX, ACP_WARM_MS, sameWarmSession, warmFingerprint, type WarmFingerprint } from "./warm.ts";

import type {
  DriverCreateInput,
  EffortLevel,
  EngineInstall,
  ProviderDriver,
  ProviderInstance,
  ProviderSnapshot,
  ModelCatalog,
  RuntimeEvent,
  RuntimeEventListener,
  SendTurnInput,
  ProviderErrorCode,
} from "../../contracts.ts";
import { newEventId, newId } from "../../contracts.ts";
import { computerProxyEnv } from "../../container-computer.ts";
import { augmentedPath } from "../../env-path.ts";

// Resolved from the server root, never relative to this file: bundling inlines
// this module two directories up, so the `".."` pair here would climb past the
// packaged server dir entirely. See server/proxy-paths.ts.
const COMPUTER_PROXY_PATH = SPAWNED_PROXIES.computer;
import { appendNative } from "../native.ts";
import { SPAWNED_PROXIES } from "../../proxy-paths.ts";

export interface AcpConfig {
  cli: string;
  fullAuto: boolean;
  /** Optional home for this instance's sessions. */
  workspace?: string;
}

/** Per-harness specifics — everything that differs between Grok, Gemini, … */
export interface AcpSupport {
  driverKind: string;
  displayName: string;
  /** Omit for subscription CLIs (the default). Custom-only CLIs sit below
   *  the picker-rail divider and have no first-party cloud catalog. */
  access?: "subscription" | "custom";
  models: ModelCatalog;
  /** Effort levels this harness's CLI accepts, ascending. Omit when it has
   * no reasoning-effort control. Static for the same reason `models` is:
   * describe() runs before any session exists, so there is no _meta to read
   * — eventually both should come from initialize's _meta.modelState. */
  effortLevels?: readonly EffortLevel[];
  /** Default CLI binary name if the instance config doesn't override it. */
  defaultCli: string;
  /** Optional live model catalog. A failed lookup keeps the last usable catalog. */
  resolveModels?(environment: Record<string, string | undefined>): ModelCatalog | Promise<ModelCatalog>;
  /** Native-protocol log label, e.g. "grok.acp". */
  nativeSource: string;
  /** Message shown when the CLI is present but not signed in. */
  loginNote: string;
  /** How a user installs this harness's CLI; surfaced by the setup UI. */
  install?: EngineInstall;
  /** CLI argv AFTER the binary name to enter ACP stdio mode. */
  spawnArgs(config: AcpConfig, turn: SendTurnInput): string[];
  /** Provider credential variables this ACP child is allowed to inherit. */
  credentialEnv?: readonly string[];
  /** Select the model through a session config option instead of argv, for
   *  harnesses whose ACP subcommand takes no -m (opencode). The agent must
   *  CONFIRM the requested model before we prompt: silently running a model
   *  other than the one the picker shows is the failure this guards. */
  selectModel?: { configId: string };
  /** Mutate the child env in place: strip a key, inject a policy. Receives the
   *  instance config so a support can vary with fullAuto. */
  transformEnv?(env: Record<string, string | undefined>, config: AcpConfig): void;
  /** Pick the ACP authenticate methodId from initialize's advertised
   * authMethods; return null to skip the authenticate step. */
  pickAuthMethod(authMethods: Array<{ id?: string }>): string | null;
  /** "fail": abort the turn if auth is missing/errors (subscription CLIs).
   *  "continue": proceed anyway (CLIs that work off an ambient login). */
  authFailure: "fail" | "continue";
  /** snapshot(): can this harness actually run a turn? (env already carries the
   *  merged config). May be async for harnesses that have to ask the CLI. */
  isAuthenticated(env: Record<string, string | undefined>, config: AcpConfig): boolean | Promise<boolean>;
  /** True when the engine can run usefully without a cloud login, e.g. a
   * free model pool. The UI treats it as ready and keeps sign-in optional. */
  freeAccess?(env: Record<string, string | undefined>, config: AcpConfig): boolean;
  /** Classify provider-native failures without coupling the core to messages. */
  classifyError?(error: unknown): ProviderErrorCode | undefined;
  /** Compose the session/prompt text. Default prepends the persona. */
  buildPromptText?(turn: SendTurnInput, ctx?: { resumed?: boolean }): string;
  /** Rewrite a picker id (`omlx::model`) into the CLI-native id before spawn
   * and session/select. Local inject writers live here so the child sees a
   * model it already knows. */
  resolveTurnModel?(
    model: string | undefined,
    env: Record<string, string | undefined>,
  ): string | undefined;
  /** Apply per-session settings between session/new (or session/load) and the
   * first session/prompt. Some CLIs ignore argv and take the model/mode over
   * the wire instead (droid), so this is the only place the pick can land; a
   * throw here fails the turn rather than silently running another model. */
  configureSession?(ctx: {
    request: (method: string, params: unknown, timeoutMs?: number) => Promise<any>;
    sessionId: string;
    config: AcpConfig;
    turn: SendTurnInput;
  }): Promise<void>;
}

/** permission asks answer allow/deny; form questions answer with the human's
 *  words. One resolver shape so settlement cancels both the same way. */
type AskOutcome = "allow" | "deny" | "cancel" | "answer";
type AskResolver = (outcome: AskOutcome, source?: "user" | "timeout" | "system", message?: string) => void;

/** One question inside an ACP form elicitation (opencode's `question` tool
 *  sends these). `choices` is empty for a free-text question. */
export interface FormQuestion {
  key: string;
  question: string;
  choices: Array<{ label: string; value: string }>;
  /** schema key for the optional "type your own answer" field */
  customKey?: string;
}

/** Flatten the JSON-schema form an ACP agent sends into the cards KodBot
 *  already knows how to render. Accepts both opencode's `oneOf` shape and a
 *  plain `enum`/`enumNames` list; ignores non-string fields (a boolean has no
 *  one-tap mapping) so the caller cancels instead of guessing. */
export function parseElicitationForm(schema: unknown): FormQuestion[] {
  const properties = (schema as { properties?: unknown } | undefined)?.properties;
  if (!properties || typeof properties !== "object") return [];
  const entries = Object.entries(properties as Record<string, any>);
  const custom = new Map<string, string>();
  for (const [key, spec] of entries) {
    if (key.endsWith("_custom") && spec && typeof spec === "object") {
      custom.set(key.slice(0, -"_custom".length), key);
    }
  }
  const questions: FormQuestion[] = [];
  for (const [key, spec] of entries) {
    if (!spec || typeof spec !== "object" || key.endsWith("_custom")) continue;
    if (spec.type === "boolean") continue;
    const choices: Array<{ label: string; value: string }> = [];
    if (Array.isArray(spec.oneOf)) {
      for (const option of spec.oneOf) {
        if (!option || typeof option !== "object") continue;
        const value =
          typeof option.const === "string"
            ? option.const
            : Array.isArray(option.enum) && typeof option.enum[0] === "string"
              ? option.enum[0]
              : undefined;
        if (value === undefined) continue;
        const label = typeof option.title === "string" && option.title.trim() ? option.title : value;
        choices.push({ label, value });
      }
    } else if (Array.isArray(spec.enum)) {
      spec.enum.forEach((value: unknown, index: number) => {
        if (typeof value !== "string") return;
        const label =
          Array.isArray(spec.enumNames) && typeof spec.enumNames[index] === "string"
            ? spec.enumNames[index]
            : value;
        choices.push({ label, value });
      });
    }
    questions.push({
      key,
      question: String(spec.description ?? spec.title ?? key),
      choices,
      ...(custom.has(key) ? { customKey: custom.get(key) } : {}),
    });
  }
  return questions;
}

const INIT_TIMEOUT = 20_000;
const SESSION_CONFIG_TIMEOUT = 20_000; // configureSession's per-request default
const NEW_SESSION_TIMEOUT = 30_000;
const LOAD_SESSION_TIMEOUT = 120_000; // history replay on a long thread is slow
const PROVIDER_CREDENTIAL_ENV = [
  "ANTHROPIC_API_KEY",
  "FACTORY_API_KEY",
  "GEMINI_API_KEY",
  "GOOGLE_API_KEY",
  "KIMI_API_KEY",
  "MOONSHOT_API_KEY",
  "OPENAI_API_KEY",
  "OPENCODE_API_KEY",
  "XAI_API_KEY",
] as const;

function decodeAcpConfig(defaultCli: string) {
  return (raw: unknown): AcpConfig => {
    const o = (raw ?? {}) as Record<string, unknown>;
    return {
      cli: typeof o.cli === "string" ? o.cli : defaultCli,
      fullAuto: o.fullAuto === true,
      workspace: typeof o.workspace === "string" ? o.workspace : undefined,
    };
  };
}

/** ACP `tool_call` starts with only a bare title for some agents (OpenCode
 * sends "shell"/"read"/"execute" and an empty rawInput), while the actual
 * command, path or URL arrives in the following `tool_call_update`. Build a
 * stable, human-readable title from whichever fields are present so tool
 * chips and repeat-call detection see what is really being run. */
function acpToolTitle(update: any, fallback = "tool"): string {
  const raw = update?.rawInput && typeof update.rawInput === "object" ? update.rawInput : {};
  const base = String(update?.title || update?.kind || fallback || "tool").trim() || fallback || "tool";
  const keys = ["command", "cmd", "path", "filePath", "file_path", "url", "query", "code", "pattern"];
  let detail = "";
  for (const key of keys) {
    const value = raw[key];
    if (typeof value === "string" && value.trim()) {
      detail = value;
      break;
    }
  }
  if (!detail) return base.slice(0, 80);
  const compact = detail.replace(/\s+/g, " ").trim();
  if (!compact || compact === base || base.includes(compact)) return base.slice(0, 80);
  return `${base}: ${compact}`.slice(0, 80);
}

export function createAcpDriver(support: AcpSupport): ProviderDriver<AcpConfig> {
  const DRIVER_KIND = support.driverKind;
  const SOURCE = support.nativeSource;
  const decodeConfig = decodeAcpConfig(support.defaultCli);

  return {
    driverKind: DRIVER_KIND,
    metadata: {
      displayName: support.displayName,
      supportsMultipleInstances: true,
      access: support.access ?? "subscription",
    },
    install: support.install,
    models: support.models,
    decodeConfig,
    defaultConfig: () => decodeConfig({}),

    async create(input: DriverCreateInput<AcpConfig>): Promise<ProviderInstance> {
      const { instanceId, config } = input;
      const childEnv = () => {
        const env: Record<string, string | undefined> = {
          ...process.env,
          ...input.environment,
          PATH: augmentedPath(),
        };
        const allowedCredentials = new Set(support.credentialEnv ?? []);
        for (const key of PROVIDER_CREDENTIAL_ENV) {
          if (!allowedCredentials.has(key)) delete env[key];
        }
        support.transformEnv?.(env, config);
        return env;
      };
      let models = support.models;
      const refreshModels = async () => {
        if (!support.resolveModels) return;
        try {
          const resolved = await support.resolveModels(childEnv());
          if (resolved.options.length) models = resolved;
        } catch {
          // Keep the last usable catalog when an optional discovery source is down.
        }
      };
      await refreshModels();
      const listeners = new Set<RuntimeEventListener>();
      interface Turn {
        stop: (force?: boolean) => void;
        interrupt: () => void;
        forceStop: () => void;
        turnId: string;
        asks: Map<string, AskResolver>;
        /** ACP `_session/steering`, when the agent advertises it. */
        steer?: (text: string) => Promise<boolean>;
      }
      interface Parked {
        fingerprint: WarmFingerprint;
        since: number;
        alive: () => boolean;
        stop: () => void;
        begin: (turn: SendTurnInput) => { turnId: string };
      }
      const active = new Map<string, Turn>();
      /** Processes kept warm after a successful turn, by thread. */
      const warm = new Map<string, Parked>();

      const emit = (event: RuntimeEvent) => {
        for (const l of [...listeners]) l(event);
      };
      const base = (threadId: string, turnId: string) => ({
        eventId: newEventId(),
        provider: DRIVER_KIND,
        threadId,
        turnId,
        createdAt: new Date().toISOString(),
      });

      // ACP session mcpServers: stdio is the baseline every ACP agent
      // supports (mcpCapabilities.http/.sse only add EXTRA transports), so
      // an injected stdio proxy — e.g. the peer-agent comms tool — attaches
      // fine here. env is the ACP {name,value}[] shape.
      const acpMcpServers = (turn: SendTurnInput) => {
        const servers: Array<{ name: string; command: string; args: string[]; env: Array<{ name: string; value: string }> }> = [];
        const acpEnv = (env: Record<string, string>) =>
          Object.entries(env).map(([name, value]) => ({ name, value: String(value) }));
        const agents = turn.integrations?.agents;
        if (agents) {
          servers.push({ name: "agents", command: agents.command, args: agents.args, env: acpEnv(agents.env) });
        }
        const jev = turn.integrations?.jev;
        if (jev) {
          servers.push({ name: "jev", command: jev.command, args: jev.args, env: acpEnv(jev.env) });
        }
        const composio = turn.integrations?.composio;
        if (composio) {
          servers.push({
            name: "composio",
            command: composio.command,
            args: composio.args,
            env: acpEnv(composio.env),
          });
        }
        // The bot's computer, mounted exactly like the Claude driver does.
        // Cloud boxes use the REST adapter; host and sandbox Cua connections
        // expose Cua Driver's official MCP server directly.
        const computer = turn.integrations?.computer;
        if (computer) {
          servers.push({
            name: "computer",
            command: process.execPath,
            args: [COMPUTER_PROXY_PATH],
            env: acpEnv({ ELECTRON_RUN_AS_NODE: "1", ...computerProxyEnv(computer) }),
          });
        } else if (turn.integrations?.localComputer) {
          const local = turn.integrations.localComputer;
          servers.push({
            name: "computer",
            command: local.command,
            args: local.args,
            env: acpEnv(local.env ?? {}),
          });
        }
        return servers;
      };

      const sendTurn = async (turn: SendTurnInput) => {
        const { threadId } = turn;
        if (active.has(threadId)) throw new Error("a turn is already running on this thread");
        let turnId = newId();
        const cwd = turn.cwd ?? config.workspace ?? homedir();
        const env = childEnv();
        const resolvedModel = support.resolveTurnModel?.(turn.model, env);
        const cliTurn =
          resolvedModel !== undefined && resolvedModel !== turn.model
            ? { ...turn, model: resolvedModel }
            : turn;
        const mcpServers = acpMcpServers(turn);
        const fingerprint = warmFingerprint(
          cwd,
          cliTurn.model,
          mcpServers,
          `${config.cli}\u0000${config.fullAuto ? "1" : "0"}`,
        );

        const parked = warm.get(threadId);
        if (
          parked &&
          parked.alive() &&
          sameWarmSession(parked.fingerprint, fingerprint) &&
          typeof turn.resumeCursor === "string"
        ) {
          return parked.begin(turn);
        }
        if (parked) {
          warm.delete(threadId);
          parked.stop();
        }

        const child = spawnCli(config.cli, support.spawnArgs(config, cliTurn), {
          cwd,
          env,
          stdio: ["pipe", "pipe", "pipe"],
        });

        let state = { settled: false, promptSent: false, text: "" };
        let asks = new Map<string, AskResolver>();
        // Last title shown for each ACP toolCallId this turn, so a later
        // tool_call_update can enrich a generic "shell" chip in place.
        let pendingToolTitles = new Map<string, string>();
        let nextId = 1;
        let sessionId: string | null = null;
        let steeringSupported = false;
        let interruptTimer: ReturnType<typeof setTimeout> | null = null;
        let warmTimer: ReturnType<typeof setTimeout> | null = null;
        const rpcPending = new Map<
          number,
          { resolve: (v: any) => void; reject: (e: Error) => void; timer: ReturnType<typeof setTimeout> | null }
        >();

        const send = (obj: unknown) => {
          try {
            child.stdin.write(JSON.stringify(obj) + "\n");
          } catch {}
          appendNative(threadId, { dir: "out", source: SOURCE, msg: obj });
        };
        const request = (method: string, params: unknown, timeoutMs?: number) =>
          new Promise<any>((resolve, reject) => {
            const id = nextId++;
            let timer: ReturnType<typeof setTimeout> | null = null;
            if (timeoutMs) {
              timer = setTimeout(() => {
                rpcPending.delete(id);
                reject(new Error(`${method} timed out`));
              }, timeoutMs);
              timer.unref?.();
            }
            rpcPending.set(id, { resolve, reject, timer });
            send({ jsonrpc: "2.0", id, method, params });
          });

        const stop = (force = false) => killCliTree(child, { force });

        const settle = (ok: boolean, stopReason: string | null, keep = false) => {
          if (state.settled) return;
          state.settled = true;
          if (interruptTimer) clearTimeout(interruptTimer);
          for (const finish of [...asks.values()]) finish("cancel", "system");
          for (const p of rpcPending.values()) {
            if (p.timer) clearTimeout(p.timer);
            p.reject(new Error("turn settled"));
          }
          rpcPending.clear();
          active.delete(threadId);
          if (state.text.trim()) {
            emit({ ...base(threadId, turnId), type: "item.completed", itemType: "assistant_text", text: state.text });
          }
          emit({ ...base(threadId, turnId), type: "turn.completed", ok, stopReason, cost: null });
          const alive = child.exitCode == null && child.signalCode == null;
          if (keep && ok && sessionId && alive) {
            if (warmTimer) clearTimeout(warmTimer);
            warmTimer = setTimeout(() => {
              warmTimer = null;
              if (warm.get(threadId)?.fingerprint === fingerprint) {
                warm.delete(threadId);
                stop();
              }
            }, ACP_WARM_MS);
            warmTimer.unref?.();
            // Evict the oldest parked process rather than growing the fleet.
            if (warm.size >= ACP_WARM_MAX) {
              const oldest = [...warm.entries()].sort((a, b) => a[1].since - b[1].since)[0];
              if (oldest) {
                warm.delete(oldest[0]);
                oldest[1].stop();
              }
            }
            warm.set(threadId, {
              fingerprint,
              since: Date.now(),
              alive: () => child.exitCode == null && child.signalCode == null,
              stop: () => {
                if (warmTimer) clearTimeout(warmTimer);
                warmTimer = null;
                stop();
              },
              begin: (next) => runWarmTurn(next),
            });
            return;
          }
          if (warm.get(threadId)?.fingerprint === fingerprint) warm.delete(threadId);
          if (warmTimer) clearTimeout(warmTimer);
          warmTimer = null;
          stop(); // the agent process does not exit on its own
        };

        /** Cooperative cancel sends session/cancel and allows a 5s grace;
         * a repeated Stop or explicit force request kills the process group
         * immediately and settles the turn right now. */
        const requestInterrupt = (force = false) => {
          if (force) {
            if (interruptTimer) clearTimeout(interruptTimer);
            interruptTimer = null;
            stop(true);
            settle(true, "cancelled");
            return;
          }
          // Already cancelling: another tap must not postpone settlement.
          if (interruptTimer) return;
          if (sessionId) send({ jsonrpc: "2.0", method: "session/cancel", params: { sessionId } });
          else stop();
          interruptTimer = setTimeout(() => settle(true, "cancelled"), 5_000);
          interruptTimer.unref?.();
        };

        /** Prompt the process parked for this thread again. The session and
         * its stable system text are already there; only the changing layer
         * and this turn's text go out. */
        const runWarmTurn = (next: SendTurnInput): { turnId: string } => {
          warm.delete(threadId);
          if (warmTimer) clearTimeout(warmTimer);
          warmTimer = null;
          state = { settled: false, promptSent: false, text: "" };
          asks = new Map();
          pendingToolTitles = new Map();
          turnId = newId();
          if (interruptTimer) clearTimeout(interruptTimer);
          interruptTimer = null;
          active.set(threadId, { stop, interrupt: requestInterrupt, forceStop: () => requestInterrupt(true), turnId, asks });
          wireSteering();
          emit({ ...base(threadId, turnId), type: "turn.started" });
          emit({
            ...base(threadId, turnId),
            type: "session.started",
            sessionId,
            model: cliTurn.model ?? null,
          });
          void (async () => {
            try {
              state.promptSent = true;
              const text = support.buildPromptText
                ? support.buildPromptText(next, { resumed: true })
                : userPrompt(next.system, next.text, true, next.systemUpdate);
              const result = await request("session/prompt", {
                sessionId,
                prompt: [{ type: "text", text }],
              });
              const usage = result?.usage ?? result?._meta ?? {};
              if (typeof usage.inputTokens === "number" || typeof usage.outputTokens === "number") {
                emit({
                  ...base(threadId, turnId),
                  type: "thread.token-usage.updated",
                  input: usage.inputTokens ?? 0,
                  output: usage.outputTokens ?? 0,
                });
              }
              const reason = result?.stopReason;
              if (reason === "end_turn") settle(true, null, true);
              else if (reason === "cancelled") settle(true, "cancelled");
              else settle(false, reason ?? "failed");
            } catch (e) {
              if (!state.settled) {
                const message = e instanceof Error ? e.message : String(e);
                emit({ ...base(threadId, turnId), type: "runtime.error", message });
                settle(false, "rpc_error");
              }
            }
          })();
          return { turnId };
        };

        /** An ACP form elicitation (opencode's `question` tool) becomes the
         * same question card as a provider-native ask. Multi-question forms
         * are asked one card at a time so each answer maps to its own field. */
        const handleElicitation = (msg: any) => {
          const params = msg.params ?? {};
          const questions = parseElicitationForm(params.requestedSchema);
          const answers: Record<string, string> = {};
          let index = 0;
          let currentId: string | null = null;
          let timer: ReturnType<typeof setTimeout> | null = null;
          const reply = (result: unknown) => send({ jsonrpc: "2.0", id: msg.id, result });
          const settleForm = (action: "accept" | "cancel") => {
            if (timer) clearTimeout(timer);
            timer = null;
            if (currentId) asks.delete(currentId);
            currentId = null;
            reply(action === "accept" ? { action, content: answers } : { action: "cancel" });
          };
          if (!questions.length) return settleForm("cancel");

          const askNext = () => {
            if (index >= questions.length) return settleForm("accept");
            const field = questions[index];
            const requestId = newId();
            currentId = requestId;
            const timeoutMs = resolveApprovalTimeoutMs(input.approvalTimeoutMs);
            if (timeoutMs > 0) {
              timer = setTimeout(() => {
                timer = null;
                emit({
                  ...base(threadId, turnId),
                  type: "request.overdue",
                  requestId,
                  requestType: "question",
                  tool: "ask_user",
                  summary: field.question,
                  minutes: Math.max(1, Math.round(timeoutMs / 60_000)),
                });
                finish("cancel", "timeout");
              }, timeoutMs);
              timer.unref?.();
            }
            asks.set(requestId, finish);
            emit({
              ...base(threadId, turnId),
              type: "request.opened",
              requestId,
              requestType: "question",
              tool: "ask_user",
              summary: field.question,
              ...(field.choices.length ? { choices: field.choices.map((choice) => choice.label) } : {}),
            });
          };

          const finish: AskResolver = (outcome, source = "user", message) => {
            const requestId = currentId;
            if (!requestId) return;
            const field = questions[index];
            asks.delete(requestId);
            if (timer) clearTimeout(timer);
            timer = null;
            currentId = null;
            if (outcome !== "answer") {
              emit({ ...base(threadId, turnId), type: "request.resolved", requestId, behavior: "deny", source });
              return settleForm("cancel");
            }
            const answer = (message ?? "").trim();
            const picked = field.choices.find((choice) => choice.label === answer || choice.value === answer);
            if (picked) answers[field.key] = picked.value;
            else if (field.customKey) answers[field.customKey] = answer;
            else answers[field.key] = answer;
            emit({
              ...base(threadId, turnId),
              type: "request.resolved",
              requestId,
              behavior: "answer",
              source,
              ...(answer ? { message: answer } : {}),
            });
            index += 1;
            askNext();
          };

          askNext();
        };

        const wireSteering = () => {
          if (!steeringSupported || !sessionId) return;
          const live = active.get(threadId);
          if (!live) return;
          live.steer = async (text: string) => {
            try {
              const result = await request(
                "_session/steering",
                {
                  sessionId,
                  prompt: [{ type: "text", text }],
                  _meta: { steering: { idleBehavior: "promptRequired" } },
                },
                20_000,
              );
              return result?.outcome === "injected";
            } catch {
              // Older agents do not implement the extension. Stop probing.
              steeringSupported = false;
              return false;
            }
          };
        };

        // server→client requests: permission asks and form questions
        const handleServerRequest = (msg: any) => {
          // A parked process has no live turn: a late request cannot be shown
          // to a person, and blocking on it would freeze the next warm turn.
          if (state.settled) {
            if (msg.method === "session/request_permission") {
              return send({
                jsonrpc: "2.0",
                id: msg.id,
                result: { outcome: { outcome: "cancelled" } },
              });
            }
            return send({ jsonrpc: "2.0", id: msg.id, error: { code: -32601, message: "turn settled" } });
          }
          if (msg.method === "elicitation/create") return handleElicitation(msg);
          if (msg.method !== "session/request_permission") {
            // never leave an unknown server request hanging — the agent blocks
            return send({ jsonrpc: "2.0", id: msg.id, error: { code: -32601, message: "method not found" } });
          }
          const params = msg.params ?? {};
          const options: Array<{ optionId?: string; kind?: string }> = Array.isArray(params.options) ? params.options : [];
          const optionFor = (want: "allow" | "reject") =>
            options.find((o) => String(o.kind ?? "").startsWith(want) && typeof o.optionId === "string")?.optionId ?? null;
          const cancelled = { outcome: { outcome: "cancelled" } };
          const missing = (want: string) =>
            emit({
              ...base(threadId, turnId),
              type: "runtime.error",
              message: `${DRIVER_KIND} offered no "${want}" permission option — cancelling the request instead of guessing`,
            });

          const toolCall = params.toolCall ?? {};
          if (config.fullAuto) {
            const allow = optionFor("allow");
            if (!allow) missing("allow");
            return send({
              jsonrpc: "2.0",
              id: msg.id,
              result: allow ? { outcome: { outcome: "selected", optionId: allow } } : cancelled,
            });
          }
          const kind = String(toolCall.kind ?? "");
          const tool = kind === "execute" ? "shell" : kind === "edit" ? "edit" : kind || "tool";
          const summary = String(toolCall.rawInput?.command ?? toolCall.title ?? tool).slice(0, 200);
          const requestId = newId();
          let timer: ReturnType<typeof setTimeout> | null = null;
          const finish: AskResolver = (outcome, source = "user") => {
            if (!asks.delete(requestId)) return;
            if (timer) clearTimeout(timer);
            timer = null;
            const want = outcome === "allow" ? "allow" : "reject";
            const optionId = outcome === "cancel" ? null : optionFor(want);
            if (outcome !== "cancel" && !optionId) missing(want);
            send({
              jsonrpc: "2.0",
              id: msg.id,
              result: optionId ? { outcome: { outcome: "selected", optionId } } : cancelled,
            });
            emit({
              ...base(threadId, turnId),
              type: "request.resolved",
              requestId,
              behavior: optionId && outcome === "allow" ? "allow" : "deny",
              source: optionId ? source : "system",
            });
          };
          const timeoutMs = resolveApprovalTimeoutMs(input.approvalTimeoutMs);
          if (timeoutMs > 0) {
            timer = setTimeout(() => {
              timer = null;
              emit({
                ...base(threadId, turnId),
                type: "request.overdue",
                requestId,
                requestType: "permission",
                tool,
                summary,
                minutes: Math.max(1, Math.round(timeoutMs / 60_000)),
              });
            }, timeoutMs);
            timer.unref?.();
          }
          asks.set(requestId, finish);
          emit({
            ...base(threadId, turnId),
            type: "request.opened",
            requestId,
            requestType: "permission",
            tool,
            summary,
          });
        };

        const handleNotification = (msg: any) => {
          // Vendor side-channels (e.g. grok's `_x.ai/*`) are teed to the
          // native log but never normalized: the prompt result is the settle.
          // A parked process must not leak a late chunk into the finished
          // turn's transcript.
          if (state.settled) return;
          if (msg.method !== "session/update") return;
          const p = msg.params ?? {};
          if (!state.promptSent || p._meta?.isReplay === true) return;
          const u = p.update ?? {};
          switch (u.sessionUpdate) {
            case "agent_message_chunk": {
              const delta = u.content?.text;
              if (typeof delta === "string" && delta) {
                state.text += delta;
                emit({ ...base(threadId, turnId), type: "content.delta", streamKind: "assistant_text", delta });
              }
              break;
            }
            case "agent_thought_chunk": {
              const delta = u.content?.text;
              if (typeof delta === "string" && delta) {
                emit({ ...base(threadId, turnId), type: "content.delta", streamKind: "reasoning_text", delta });
              }
              break;
            }
            case "tool_call": {
              const itemId = typeof u.toolCallId === "string" ? u.toolCallId : undefined;
              const title = acpToolTitle(u);
              if (itemId) pendingToolTitles.set(itemId, title);
              emit({
                ...base(threadId, turnId),
                type: "item.started",
                itemType: "tool",
                itemId: u.toolCallId,
                title,
              });
              break;
            }
            case "tool_call_update": {
              const itemId = typeof u.toolCallId === "string" ? u.toolCallId : undefined;
              if (itemId) {
                const previous = pendingToolTitles.get(itemId);
                let next = acpToolTitle(u, previous);
                // Never regress an enriched chip back to a bare title when a
                // later status-only update repeats the generic name.
                if (previous !== undefined && /\s|\//.test(previous.trim()) && !/\s|\//.test(next.trim())) {
                  next = previous;
                }
                if (previous !== undefined && next !== previous) {
                  pendingToolTitles.set(itemId, next);
                  emit({
                    ...base(threadId, turnId),
                    type: "item.updated",
                    itemType: "tool",
                    itemId,
                    title: next,
                  });
                }
              }
              if (u.status === "completed" || u.status === "failed") {
                if (itemId) pendingToolTitles.delete(itemId);
                emit({
                  ...base(threadId, turnId),
                  type: "item.completed",
                  itemType: "tool",
                  itemId: u.toolCallId,
                  ok: u.status !== "failed",
                });
              }
              break;
            }
          }
        };

        let buf = "";
        // decode as UTF-8 across chunk boundaries — a raw `buf += chunk` splits
        // multibyte characters that straddle two reads and corrupts the text
        child.stdout.setEncoding("utf8");
        child.stdout.on("data", (chunk) => {
          buf += chunk;
          let nl;
          while ((nl = buf.indexOf("\n")) !== -1) {
            const line = buf.slice(0, nl);
            buf = buf.slice(nl + 1);
            if (!line.trim()) continue;
            let msg: any;
            try {
              msg = JSON.parse(line);
            } catch {
              continue;
            }
            appendNative(threadId, { dir: "in", source: SOURCE, msg });
            if (msg.id !== undefined && (msg.result !== undefined || msg.error !== undefined)) {
              const pend = rpcPending.get(msg.id);
              if (pend) {
                rpcPending.delete(msg.id);
                if (pend.timer) clearTimeout(pend.timer);
                if (msg.error) {
                  const error = new Error(msg.error.message ?? JSON.stringify(msg.error));
                  Object.assign(error, { code: msg.error.code, data: msg.error.data });
                  pend.reject(error);
                } else {
                  pend.resolve(msg.result);
                }
              }
            } else if (msg.id !== undefined && msg.method) {
              handleServerRequest(msg);
            } else if (msg.method) {
              handleNotification(msg);
            }
          }
        });

        let stderr = "";
        child.stderr.on("data", (c) => {
          stderr += c;
          if (stderr.length > 8192) stderr = stderr.slice(-8192);
        });
        child.on("error", (e) => {
          emit({ ...base(threadId, turnId), type: "runtime.error", ...describeSpawnFailure(e, config.cli) });
          settle(false, "spawn_error");
        });
        child.on("close", (code) => {
          if (!state.settled) {
            emit({
              ...base(threadId, turnId),
              type: "runtime.error",
              message: `${DRIVER_KIND} exited ${code} before the prompt result${stderr ? `: ${stderr.trim().slice(-300)}` : ""}`,
            });
            settle(false, "exit_before_result");
          }
        });

        active.set(threadId, { stop, interrupt: requestInterrupt, forceStop: () => requestInterrupt(true), turnId, asks });
        emit({ ...base(threadId, turnId), type: "turn.started" });

        (async () => {
          try {
            const init = await request(
              "initialize",
              {
                protocolVersion: 1,
                // form: the agent may ask the human a structured question
                // (opencode's `question` tool renders as tapping one option
                // instead of typing; without this it gives up and asks in
                // prose). Only a capability bit — the agent still decides.
                clientCapabilities: {
                  fs: { readTextFile: false, writeTextFile: false },
                  elicitation: { form: {} },
                },
              },
              INIT_TIMEOUT,
            );
            if (init?._meta?.steering?.supported === true) steeringSupported = true;
            const methods: Array<{ id?: string }> = Array.isArray(init?.authMethods) ? init.authMethods : [];
            const methodId = support.pickAuthMethod(methods);
            if (methodId) {
              try {
                await request("authenticate", { methodId }, INIT_TIMEOUT);
              } catch {
                if (support.authFailure === "fail") throw new Error(support.loginNote);
                // else: proceed on an ambient login
              }
            } else if (support.authFailure === "fail") {
              throw new Error(support.loginNote);
            }

            const cursor = typeof turn.resumeCursor === "string" ? turn.resumeCursor : null;
            let sessionResult: any = null;
            let loadedFromCursor = false;
            if (cursor) {
              try {
                sessionResult = await request(
                  "session/load",
                  { sessionId: cursor, cwd, mcpServers },
                  LOAD_SESSION_TIMEOUT,
                );
                sessionId = cursor;
                loadedFromCursor = true;
              } catch {
                /* session gone, load unsupported, or too slow — start fresh */
              }
            }
            if (!sessionId) {
              sessionResult = await request("session/new", { cwd, mcpServers }, NEW_SESSION_TIMEOUT);
              sessionId = typeof sessionResult?.sessionId === "string" ? sessionResult.sessionId : null;
              if (!sessionId) throw new Error("session/new returned no sessionId");
            }
            let selectedModel: string | null = null;
            let sessionStarted = false;
            const emitSessionStarted = () => {
              if (sessionStarted) return;
              sessionStarted = true;
              emit({
                ...base(threadId, turnId),
                type: "session.started",
                sessionId,
                model: selectedModel ?? init?._meta?.modelState?.currentModelId ?? cliTurn.model ?? null,
              });
            };

            try {
              if (support.selectModel) {
                const { configId } = support.selectModel;
                const currentOf = (r: any) =>
                  (Array.isArray(r?.configOptions) ? r.configOptions : []).find((o: any) => o?.id === configId)
                    ?.currentValue ?? null;
                selectedModel = currentOf(sessionResult);
                if (cliTurn.model && cliTurn.model !== selectedModel) {
                  selectedModel = currentOf(
                    await request(
                      "session/set_config_option",
                      { sessionId, configId, value: cliTurn.model },
                      INIT_TIMEOUT,
                    ),
                  );
                  // an agent that answers OK but keeps its old model is worse than
                  // one that errors: it burns a paid turn on the wrong thing
                  if (selectedModel !== cliTurn.model) {
                    throw new Error(
                      `${DRIVER_KIND} did not switch to ${cliTurn.model} (still ${selectedModel ?? "unknown"})`,
                    );
                  }
                }
              }

              if (support.configureSession) {
                await support.configureSession({
                  request: (method, params, timeoutMs) =>
                    request(method, params, timeoutMs ?? SESSION_CONFIG_TIMEOUT),
                  sessionId,
                  config,
                  turn: cliTurn,
                });
              }
            } catch (error) {
              // session.started is the only place the resume cursor is recorded,
              // so a rejected setting must not orphan a session we just created.
              emitSessionStarted();
              throw error;
            }
            emitSessionStarted();
            wireSteering();
            state.promptSent = true;
            // A failed session/load starts a brand-new session: it must
            // receive the standing layer even though a cursor was offered.
            const resumed = loadedFromCursor;
            const text = support.buildPromptText
              ? support.buildPromptText(turn, { resumed })
              : userPrompt(turn.system, turn.text, resumed, turn.systemUpdate);
            const result = await request("session/prompt", {
              sessionId,
              prompt: [{ type: "text", text }],
            });
            // opencode 1.18.18 reports usage at the result root; grok and
            // gemini put it under _meta. Read both rather than lose the count.
            const usage = result?.usage ?? result?._meta ?? {};
            if (typeof usage.inputTokens === "number" || typeof usage.outputTokens === "number") {
              emit({
                ...base(threadId, turnId),
                type: "thread.token-usage.updated",
                input: usage.inputTokens ?? 0,
                output: usage.outputTokens ?? 0,
              });
            }
            const reason = result?.stopReason;
            if (reason === "end_turn") settle(true, null, true);
            else if (reason === "cancelled") settle(true, "cancelled");
            else settle(false, reason ?? "failed");
          } catch (e) {
            if (!state.settled) {
              const message = e instanceof Error ? e.message : String(e);
              const code = support.classifyError?.(e);
              // Authentication setup is a user action, not a retry. The
              // classifier is preferred; loginNote remains a compatibility
              // fallback for existing ACP supports.
              const needsAuth = code === "invalid_credentials" || code === "inactive_subscription"
                || message === support.loginNote;
              emit({
                ...base(threadId, turnId),
                type: "runtime.error",
                message,
                ...(needsAuth ? { setup: true } : {}),
              });
              settle(false, needsAuth ? "auth_required" : "rpc_error");
            }
          }
        })();

        return { turnId };
      };

      const snapshot = async (): Promise<ProviderSnapshot> => {
        const env = childEnv();
        const version = await new Promise<string | null>((resolve) => {
          execCli(config.cli, ["--version"], { timeout: 8000, env }, (err, stdout) =>
            resolve(err ? null : stdout.trim()),
          );
        });
        if (!version) return { state: "unavailable", reason: `\`${config.cli}\` CLI not found` };
        return {
          state: "available",
          version,
          authenticated: await support.isAuthenticated(env, config),
          ...(support.freeAccess?.(env, config) ? { freeAccess: true } : {}),
        };
      };

      return {
        instanceId,
        driverKind: DRIVER_KIND,
        displayName: input.displayName,
        enabled: input.enabled,
        get models() {
          return models;
        },
        refreshModels: support.resolveModels ? refreshModels : undefined,
        snapshot,
        adapter: {
          provider: DRIVER_KIND,
          capabilities: {
            sessionModelSwitch: "unsupported",
            agentsMcp: true,
            jevMcp: true,
            computerMcp: true,
            composioMcp: true,
            systemChannel: "prompt",
            effortLevels: support.effortLevels,
          },
          sendTurn,
          interruptTurn: async (threadId) => active.get(threadId)?.interrupt(),
          forceStopTurn: async (threadId) => active.get(threadId)?.forceStop(),
          steerTurn: async (threadId, text) => active.get(threadId)?.steer?.(text) ?? false,
          respondToRequest: async (threadId, requestId, decision) => {
            const turn = active.get(threadId);
            const finish = turn?.asks.get(requestId);
            if (!finish) return "unavailable"; // settled, timed out, or turn gone
            if (decision.behavior === "answer") {
              finish("answer", "user", decision.message);
              return "answered";
            }
            finish(decision.behavior, "user");
            return decision.behavior === "allow" ? "allowed-once" : "rejected";
          },
          hasSession: (threadId) => active.has(threadId),
          stopAll: async () => {
            for (const { stop } of active.values()) stop();
            for (const parked of warm.values()) parked.stop();
            warm.clear();
          },
          onEvent: (listener) => {
            listeners.add(listener);
            return () => listeners.delete(listener);
          },
        },
        dispose: async () => {
          for (const { stop } of active.values()) stop();
          for (const parked of warm.values()) parked.stop();
          warm.clear();
          listeners.clear();
        },
      };
    },
  };
}
