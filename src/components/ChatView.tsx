import { Component, memo, useCallback, useDeferredValue, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import {
  AlertTriangle,
  ArrowDown,
  BookOpen,
  Brain,
  Check,
  ChevronDown,
  ChevronLeft,
  ChevronRight,
  Bug,
  Clock,
  Copy,
  CornerUpRight,
  Crown,
  ExternalLink,
  FileCode2,
  Folder,
  Loader2,
  MessageCircle,
  Monitor,
  Pencil,
  PenLine,
  RefreshCw,
  Reply,
  Search,
  Square,
  Terminal,
  Webhook,
  X,
} from "lucide-react";
import { costCaption, formatTokens, formatUsd, usageChip } from "@/lib/usage";
import { publicBase } from "@/lib/public-url";
import {
  api,
  useStore,
  useStreaming,
  formatTime,
  messageVersions,
  visibleMessages,
  type Bot,
  type InstanceInfo,
  type Message,
} from "@/state/store";
import { EngineSetup } from "./EngineSetup";
import { CrewAvatar } from "./Avatar";
import { displayRole, stateForBot } from "@/lib/mascot";
import { showWorkingDots } from "@/lib/turn-tail";
import {
  latestProgress,
  latestUserPrompt,
  progressAction,
  shouldShowActivity,
  type ProgressAction,
} from "@/lib/chat-activity";
import { ChatMarkdown } from "./ChatMarkdown";
import { OptionCard } from "./OptionCard";
import { ApprovalCard } from "./ApprovalCard";
import { Composer } from "./Composer";
import { ConnectorCard } from "./ConnectorCard";
import { ForwardDialog } from "./ForwardDialog";
import { ModelPicker } from "./ModelPicker";
import { RenameTitle } from "./RenameTitle";
import { TaskPicker } from "./TaskPicker";
import { ReactionBar, ReactionChips } from "./Reactions";
import { SpeakButton } from "./SpeakButton";
import { CallButton, CallOverlay } from "./CallView";
import { cn } from "@/lib/cn";
import { useFocusMessage } from "@/lib/focus-message";
import { webhookMessageView } from "@/lib/webhook-message";
import { BOTTOM_FOLLOW_THRESHOLD, shouldResumeBottomFollow } from "@/lib/bottom-follow";
import { useI18n } from "@/lib/i18n";
import { copyText } from "@/lib/clipboard";
import { PAGE_IFRAME_SANDBOX } from "@/lib/page-bridge";
import { useDeveloperMode } from "@/lib/dev-mode";
import {
  TRANSCRIPT_WINDOW_SIZE,
  expandWindowStart,
  focusWindowRange,
  resolveTranscriptWindow,
  tailWindowStart,
} from "@/lib/transcript-window";

/** Long user messages collapse behind a fade so pasted walls of text don't
 * bury the conversation; bots get full markdown. */
const USER_COLLAPSE_CHARS = 600;
const USER_COLLAPSE_LINES = 8;

/** "Today" / "Yesterday" / "Mon, Aug 11" — real dates, not a hardcoded label. */
function dayLabel(
  at: number,
  t: (source: string) => string,
  locale: "en" | "bg",
): string {
  const d = new Date(at);
  const now = new Date();
  const startOfDay = (x: Date) => new Date(x.getFullYear(), x.getMonth(), x.getDate()).getTime();
  const diffDays = Math.round((startOfDay(now) - startOfDay(d)) / 86_400_000);
  if (diffDays === 0) return t("Today");
  if (diffDays === 1) return t("Yesterday");
  return d.toLocaleDateString(locale === "bg" ? "bg-BG" : [], { weekday: "short", month: "short", day: "numeric" });
}

function DaySeparator({ at }: { at: number }) {
  const { t, locale } = useI18n();
  return (
    <div className="py-3 text-center text-[13px] text-ink-secondary">
      {dayLabel(at, t, locale)} {formatTime(at)}
    </div>
  );
}

/** Hover/focus-revealed copy control shared by user + bot bubbles. */
function CopyButton({ text, className }: { text: string; className?: string }) {
  const { t } = useI18n();
  const [copyState, setCopyState] = useState<"idle" | "copied" | "failed">("idle");
  const copy = async () => {
    const ok = await copyText(text);
    setCopyState(ok ? "copied" : "failed");
    setTimeout(() => setCopyState("idle"), ok ? 1200 : 3000);
  };
  return (
    <button
      onClick={() => void copy()}
      aria-label={t("Copy message")}
      title={copyState === "failed" ? t("Copy failed — select the text and press Ctrl+C") : t("Copy message")}
      className={cn(
        "rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100",
        className,
      )}
    >
      {copyState === "copied" ? <Check size={14} className="text-success" /> : <Copy size={14} />}
    </button>
  );
}

/** Live extended thinking: shimmer label + collapsible reasoning text.
 * Ephemeral — rendered only while the turn runs, dropped when it settles. */
function ThinkingStrip({ text, active, defaultOpen = false }: { text: string; active: boolean; defaultOpen?: boolean }) {
  const { t } = useI18n();
  const [open, setOpen] = useState(defaultOpen);
  const tailRef = useRef<HTMLDivElement>(null);
  useEffect(() => {
    if (open) tailRef.current?.scrollTo({ top: tailRef.current.scrollHeight });
  }, [text, open]);
  return (
    <div className="flex w-full justify-start">
      <div className="max-w-[70%] min-w-[200px]">
        <button
          onClick={() => setOpen((o) => !o)}
          aria-expanded={open}
          className="flex items-center gap-1.5 rounded-md px-1 py-0.5 text-[12.5px] hover:bg-raised/40"
        >
          <Brain size={13} className="text-ink-secondary" />
          <span className={cn(active ? "thinking-shimmer animate-shimmer" : "text-ink-secondary")}>
            {active ? t("Thinking…") : t("Thought process")}
          </span>
          <ChevronDown size={12} className={cn("text-ink-secondary transition-transform", open && "rotate-180")} />
        </button>
        {open ? (
          <div
            ref={tailRef}
            className="mt-1 max-h-80 overflow-y-auto rounded-lg border border-hairline/30 bg-panel px-3 py-2 text-[12.5px] leading-relaxed whitespace-pre-wrap text-ink-secondary"
          >
            {text}
          </div>
        ) : (
          active && (
            <div className="mt-0.5 truncate pl-6 text-[12px] text-ink-secondary/70">
              {text.slice(-120).split("\n").pop()}
            </div>
          )
        )}
      </div>
    </div>
  );
}

/** A failed turn: a real error block with a retry, not a truncated pill.
 *
 * A `setup` error — CLI missing, or installed but not signed in — shows what
 * to do instead of a Retry, because retrying hits the same wall every time.
 * Once the engine reports itself fixed the card flips back to Retry, which
 * (with the on-focus re-probe) happens by itself when the user returns from
 * the terminal. */
function ErrorRow({
  message,
  onRetry,
  setupInstance,
}: {
  message: string;
  onRetry?: () => void;
  setupInstance?: InstanceInfo;
}) {
  const { t } = useI18n();
  return (
    <div className="flex justify-start">
      <div className="max-w-[70%] rounded-xl border border-danger/30 bg-danger/10 px-3.5 py-2.5 text-[13.5px] text-danger">
        <div className="flex items-start gap-2">
          <AlertTriangle size={15} className="mt-0.5 shrink-0" />
          <span className="min-w-0 break-words">{message}</span>
        </div>
        {setupInstance &&
        !(setupInstance.snapshot.state === "available" && setupInstance.snapshot.authenticated !== false) ? (
          <EngineSetup instance={setupInstance} className="mt-2 text-ink-secondary" />
        ) : (
          onRetry && (
            <button
              onClick={onRetry}
              className="mt-1.5 flex items-center gap-1.5 rounded-full border border-danger/30 px-2.5 py-1 text-[12.5px] hover:bg-danger/15"
            >
              <RefreshCw size={12} /> {t("Retry")}
            </button>
          )
        )}
      </div>
    </div>
  );
}

/** One bad markdown node must not white-screen the app — the transcript
 * degrades to a plain-text bubble instead. */
class MessageBoundary extends Component<{ children: ReactNode; fallbackText: string }, { failed: boolean }> {
  state = { failed: false };
  static getDerivedStateFromError() {
    return { failed: true };
  }
  render() {
    if (this.state.failed) {
      return (
        <div className="max-w-[70%] rounded-2xl bg-card px-4 py-2.5 text-[15px] leading-relaxed whitespace-pre-wrap text-ink">
          {this.props.fallbackText}
        </div>
      );
    }
    return this.props.children;
  }
}

/** Inline editor a user bubble turns into: Enter sends (forking the
 * conversation), Esc cancels. Shift+Enter for a newline, like everywhere. */
function BubbleEditor({
  initial,
  onCancel,
  onSubmit,
}: {
  initial: string;
  onCancel: () => void;
  onSubmit: (text: string) => void;
}) {
  const { t } = useI18n();
  const [draft, setDraft] = useState(initial);
  const ref = useRef<HTMLTextAreaElement>(null);
  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    el.focus();
    el.setSelectionRange(el.value.length, el.value.length);
  }, []);
  const submit = () => {
    if (draft.trim()) onSubmit(draft.trim());
  };
  return (
    <div className="w-full max-w-[70%] rounded-2xl border border-hairline/40 bg-bubble-user px-4 py-3">
      <textarea
        ref={ref}
        value={draft}
        onChange={(e) => setDraft(e.target.value)}
        onKeyDown={(e) => {
          // isComposing: an IME confirm-Enter must not submit the edit
          if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) {
            e.preventDefault();
            submit();
          }
          if (e.key === "Escape") onCancel();
        }}
        rows={Math.min(10, Math.max(2, draft.split("\n").length))}
        className="w-full resize-none bg-transparent text-[15px] leading-relaxed text-ink focus:outline-none"
      />
      <div className="mt-2 flex items-center justify-end gap-2">
        <button
          onClick={onCancel}
          className="rounded-full px-3 py-1 text-[13px] text-ink-secondary hover:bg-raised hover:text-ink"
        >
          {t("Cancel")}
        </button>
        <button
          onClick={submit}
          disabled={!draft.trim()}
          className="rounded-full bg-accent px-3 py-1 text-[13px] font-medium text-white disabled:opacity-40"
        >
          {t("Send")}
        </button>
      </div>
    </div>
  );
}

/** The message a reply answers, quoted above it. The excerpt is produced and
 * bounded by the server, so this never grows into a second copy. */
function ReplyQuote({ reply, author }: { reply: NonNullable<Message["replyTo"]>; author: string }) {
  const { t } = useI18n();
  return (
    <div className="mb-2 rounded-lg border-l-2 border-accent/60 bg-black/15 px-2.5 py-1.5">
      <div className="truncate text-[10.5px] font-semibold text-accent">
        {reply.role === "bot" ? author : t("You")}
      </div>
      <div className="line-clamp-3 whitespace-pre-wrap text-[12px] leading-snug text-ink/80">
        {reply.text || t("Message")}
      </div>
    </div>
  );
}

function ForwardedQuote({ forwarded }: { forwarded: NonNullable<Message["forwarded"]> }) {
  const { t } = useI18n();
  const name = forwarded.fromBotId ? `@${forwarded.fromName}` : forwarded.fromName;
  return (
    <div className="mb-2 rounded-lg border-l-2 border-accent/60 bg-black/15 px-2.5 py-1.5">
      <div className="flex items-center gap-1.5 text-[10.5px] font-semibold text-accent">
        <CornerUpRight size={11} className="shrink-0" />
        <span>{t("Forwarded from {name}", { name })}</span>
      </div>
      {forwarded.note && (
        <div className="mt-1 whitespace-pre-wrap text-[11.5px] leading-snug text-ink/80">
          {t("Note")}: {forwarded.note}
        </div>
      )}
    </div>
  );
}

function Bubble({
  bot,
  message,
  editing,
  isLastBotText,
  onStartEdit,
  onCancelEdit,
  onSubmitEdit,
  onRegenerate,
  onReply,
  onForward,
}: {
  bot: Bot;
  message: Message;
  editing: boolean;
  isLastBotText: boolean;
  onStartEdit: () => void;
  onCancelEdit: () => void;
  onSubmitEdit: (text: string) => void;
  onRegenerate?: () => void;
  onReply: (message: Message) => void;
  onForward: (message: Message) => void;
}) {
  const { dispatch } = useStore();
  const { t } = useI18n();
  const user = message.role === "user";
  const [expanded, setExpanded] = useState(false);
  const text = message.text ?? "";
  const webhookView = user ? webhookMessageView(text) : null;
  const visibleText = webhookView?.task ?? text;
  const collapsible =
    user && !webhookView && !expanded && (visibleText.length > USER_COLLAPSE_CHARS || visibleText.split("\n").length > USER_COLLAPSE_LINES);
  const canReply = message.kind === "text" && Boolean(text.trim()) && !webhookView;
  const canForward = message.kind === "text" && Boolean(text.trim()) && !webhookView;

  if (user && editing && !webhookView) {
    return (
      <div className="flex w-full justify-end">
        <BubbleEditor initial={text} onCancel={onCancelEdit} onSubmit={onSubmitEdit} />
      </div>
    );
  }

  // "‹ 2/3 ›" under an edited message — every fork it belongs to
  const versions = user ? messageVersions(bot, message) : [message];
  const versionIndex = versions.findIndex((v) => v.id === message.id);
  const switchTo = (v: Message | undefined) => {
    if (v && !bot.busy) dispatch({ type: "switchBranch", botId: bot.id, messageId: v.id });
  };

  return (
    <div className={cn("group animate-msg-in flex w-full flex-col", user ? "items-end" : "items-start")}>
      <div className={cn("flex w-full items-center gap-1.5", user ? "justify-end" : "justify-start")}>
        {/* editing rewinds the thread, so it waits for the turn to end —
            same rule as the version switcher below */}
        {user && message.kind === "text" && !webhookView && !bot.busy && (
          <button
            onClick={onStartEdit}
            aria-label={t("Edit message")}
            className="rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100"
            title={t("Edit message")}
          >
            <Pencil size={14} />
          </button>
        )}
        {canReply && (
          <button
            onClick={() => onReply(message)}
            aria-label={t("Reply to message")}
            title={t("Reply to message")}
            className="rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100"
          >
            <Reply size={14} />
          </button>
        )}
        {canForward && (
          <button
            onClick={() => onForward(message)}
            aria-label={t("Forward to another bot")}
            title={t("Forward to another bot")}
            className="rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100"
          >
            <CornerUpRight size={14} />
          </button>
        )}
        {user && message.kind === "text" && <ReactionBar threadId={bot.threadId} message={message} />}
        {user && <CopyButton text={visibleText} />}
        {!user && message.kind === "text" && Boolean(text.trim()) && (
          <SaveKnowledgeButton bot={bot} message={message} />
        )}
        <div
          className={cn(
            "max-w-[70%] rounded-2xl text-[15px] leading-relaxed",
            user && webhookView
              ? "overflow-hidden border border-accent/25 bg-card text-ink shadow-[0_10px_30px_rgba(0,0,0,0.18)]"
              : user
                ? "bg-bubble-user px-4 py-2.5 whitespace-pre-wrap text-ink"
                : "bg-card px-4 py-2.5 text-ink",
          )}
          title={new Date(message.at).toLocaleString()}
        >
          {user && webhookView ? (
            <div className="min-w-[300px] max-w-[520px]">
              <div className="flex items-center gap-2 border-b border-accent/15 bg-accent/[0.055] px-4 py-2.5 text-[11.5px] font-medium text-accent">
                <Webhook size={13} />
                <span>{t("Webhook task")}</span>
              </div>
              <div className="px-4 py-3 whitespace-pre-wrap">{webhookView.task}</div>
              {webhookView.payload && (
                <details className="border-t border-hairline/30 bg-inset/25 px-4 py-2.5 text-[11.5px] text-ink-secondary">
                  <summary className="cursor-pointer select-none hover:text-ink">{t("View event payload")}</summary>
                  <pre className="mt-2 max-h-48 overflow-auto rounded-lg border border-hairline/25 bg-black/25 p-3 font-mono text-[10.5px] leading-relaxed whitespace-pre-wrap text-ink-secondary">{webhookView.payload}</pre>
                </details>
              )}
            </div>
          ) : user ? (
            <>
              {message.forwarded && <ForwardedQuote forwarded={message.forwarded} />}
              {message.replyTo && <ReplyQuote reply={message.replyTo} author={message.replyTo.fromName ?? bot.name} />}
              <div
                className={cn(collapsible && "max-h-40 overflow-hidden [mask-image:linear-gradient(to_bottom,black_60%,transparent)]")}
              >
                {text}
              </div>
              {collapsible && (
                <button onClick={() => setExpanded(true)} className="mt-1 text-[12.5px] text-ink-secondary hover:text-ink">
                  {t("Show full message")}
                </button>
              )}
              {expanded && (
                <button onClick={() => setExpanded(false)} className="mt-1 text-[12.5px] text-ink-secondary hover:text-ink">
                  {t("Show less")}
                </button>
              )}
            </>
          ) : (
            <>
              {message.replyTo && <ReplyQuote reply={message.replyTo} author={message.replyTo.fromName ?? bot.name} />}
              <MessageBoundary fallbackText={text}>
                <ChatMarkdown text={text} />
              </MessageBoundary>
              {message.link && (
                <button
                  onClick={() => {
                    dispatch({ type: "select", id: message.link!.botId });
                    dispatch({
                      type: "switchTask",
                      botId: message.link!.botId,
                      threadId: message.link!.threadId,
                    });
                  }}
                  className="mt-2 inline-flex items-center gap-1 rounded-lg border border-hairline/40 px-2.5 py-1 text-[11.5px] font-medium text-ink-secondary hover:bg-raised hover:text-ink"
                >
                  <ExternalLink size={11} />
                  {t(message.link.label)}
                </button>
              )}
            </>
          )}
        </div>
        {!user && (
          <div className="flex flex-col gap-0.5 self-end pb-0.5">
            {canReply && (
              <button
                onClick={() => onReply(message)}
                aria-label={t("Reply to message")}
                title={t("Reply to message")}
                className="rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100"
              >
                <Reply size={14} />
              </button>
            )}
            {canForward && (
              <button
                onClick={() => onForward(message)}
                aria-label={t("Forward to another bot")}
                title={t("Forward to another bot")}
                className="rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100"
              >
                <CornerUpRight size={14} />
              </button>
            )}
            <CopyButton text={text} />
            {message.kind === "text" && (
              <SpeakButton text={text} botId={bot.id} messageId={message.id} voiceId={bot.voice} />
            )}
            {isLastBotText && !bot.busy && onRegenerate && (
              <button
                onClick={onRegenerate}
                aria-label={t("Regenerate response")}
                title={t("Regenerate response")}
                className="rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100"
              >
                <RefreshCw size={14} />
              </button>
            )}
          </div>
        )}
        {!user && message.kind === "text" && <ReactionBar threadId={bot.threadId} message={message} />}
        <span
          className={cn(
            "self-end pb-1 text-[11px] tabular-nums text-ink-secondary/70 opacity-0 transition-opacity group-hover:opacity-100",
            user ? "order-first mr-1" : "ml-1",
          )}
        >
          {formatTime(message.at)}
        </span>
      </div>
      {/* busy-gated so a flag stranded by a server restart shows nothing */}
      {user && message.queued && bot.busy && (
        <div className="mt-1 flex items-center gap-1 pr-1 text-[11px] text-ink-secondary/70">
          <Clock size={11} aria-hidden="true" />
          <span>{t("Queued — sends when this turn finishes")}</span>
        </div>
      )}
      <ReactionChips threadId={bot.threadId} message={message} align={user ? "right" : "left"} />
      {versions.length > 1 && (
        <div className="mt-1 flex items-center gap-0.5 pr-1 text-[12px] text-ink-secondary">
          <button
            onClick={() => switchTo(versions[versionIndex - 1])}
            disabled={versionIndex <= 0 || bot.busy}
            className="rounded p-0.5 hover:bg-raised hover:text-ink disabled:opacity-30 disabled:hover:bg-transparent"
            title={t("Previous version")}
          >
            <ChevronLeft size={14} />
          </button>
          <span className="tabular-nums">
            {versionIndex + 1}/{versions.length}
          </span>
          <button
            onClick={() => switchTo(versions[versionIndex + 1])}
            disabled={versionIndex >= versions.length - 1 || bot.busy}
            className="rounded p-0.5 hover:bg-raised hover:text-ink disabled:opacity-30 disabled:hover:bg-transparent"
            title={t("Next version")}
          >
            <ChevronRight size={14} />
          </button>
        </div>
      )}
    </div>
  );
}

/** A tool run: spinner while live, check/cross once settled. */
function ActivityChip({ message }: { message: Message }) {
  const { dispatch } = useStore();
  const { t } = useI18n();
  const tool = message.tool;
  if (!tool) return null;
  // bot⇄bot comm chip: opens the channel where the exchange lives
  const comm = message.comm;
  if (comm) {
    return (
      <div className="flex justify-start">
        <button
          onClick={() => dispatch({ type: "select", id: comm.groupId })}
          title={t("Open the conversation with {name}", { name: comm.withName })}
          className="flex items-center gap-2 rounded-full border border-hairline/40 bg-panel px-3 py-1.5 text-[13px] text-ink-secondary hover:bg-raised hover:text-ink"
        >
          <CrewAvatar color={comm.withColor} state="happy" size={16} />
          <span className="max-w-[480px] truncate">{tool.name}</span>
          <ChevronRight size={13} />
        </button>
      </div>
    );
  }
  const failed = tool.ok === false;
  return (
    <div className="flex justify-start">
      <div
        className={cn(
          "flex items-center gap-2 rounded-full border border-hairline/40 bg-panel px-3 py-1.5 text-[13px]",
          failed ? "text-danger" : "text-ink-secondary",
        )}
      >
        {tool.ok === undefined ? (
          <Loader2 size={13} className="animate-spin" />
        ) : failed ? (
          <X size={13} />
        ) : (
          <Check size={13} className="text-success" />
        )}
        <span className="max-w-[480px] truncate font-mono">{tool.name}</span>
      </div>
    </div>
  );
}

function ScreenFrame({ png, mime }: { png: string; mime?: string }) {
  const { t } = useI18n();
  return (
    <div className="flex justify-start">
      <img
        src={`data:${mime ?? "image/png"};base64,${png}`}
        alt={t("Bot's screen")}
        className="max-w-[70%] rounded-2xl border border-hairline/40"
      />
    </div>
  );
}

/** A page the bot wrote this turn. The document is served with a sandbox
 * CSP and framed without same-origin access, so a dashboard cannot read the
 * chat around it. */
function PageArtifactCard({ page }: { page: NonNullable<Message["page"]> }) {
  const { t } = useI18n();
  const { state } = useStore();
  const [previewOpen, setPreviewOpen] = useState(false);
  const path = `/api/bots/${encodeURIComponent(page.botId)}/pages/${encodeURIComponent(page.name)}`;
  // preview from the window's own origin (works on loopback); open in the
  // browser at the address other devices can reach
  const url = `${window.location.origin}${path}`;
  const externalUrl = `${publicBase(state.config)}${path}`;
  const size = page.bytes < 1024 ? `${page.bytes} B` : `${Math.round(page.bytes / 102.4) / 10} KB`;
  const openInBrowser = () => window.open(externalUrl, "_blank", "noopener,noreferrer");

  useEffect(() => {
    if (!previewOpen) return;
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") setPreviewOpen(false);
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [previewOpen]);

  // A page that submits its form asks to be dismissed; the preview it was
  // opened in is the only surface that can act on that.
  useEffect(() => {
    const onClose = (event: Event) => {
      const detail = (event as CustomEvent<{ botId?: string }>).detail;
      if (detail?.botId === page.botId) setPreviewOpen(false);
    };
    window.addEventListener("kodbot:page-close", onClose);
    return () => window.removeEventListener("kodbot:page-close", onClose);
  }, [page.botId]);

  return (
    <>
      <div className="flex w-full justify-start">
        <div className="w-full max-w-[680px] overflow-hidden rounded-2xl border border-hairline/40 bg-card">
          <div className="flex items-center gap-2.5 border-b border-hairline/40 px-4 py-2.5">
            <FileCode2 size={16} className="shrink-0 text-accent" />
            <div className="min-w-0 flex-1">
              <div className="truncate text-[13px] font-semibold text-ink">{page.title}</div>
              <div className="truncate font-mono text-[10.5px] text-ink-secondary/80">
                {page.name} · {size} · {formatTime(page.updatedAt)}
              </div>
            </div>
            <button
              onClick={openInBrowser}
              aria-label={t("Open in a new window")}
              title={t("Open in a new window")}
              className="shrink-0 rounded-lg p-1.5 text-ink-secondary hover:bg-raised hover:text-ink"
            >
              <ExternalLink size={14} />
            </button>
          </div>
          <div
            role="button"
            tabIndex={0}
            onClick={() => setPreviewOpen(true)}
            onKeyDown={(event) => {
              if (event.key !== "Enter" && event.key !== " ") return;
              event.preventDefault();
              setPreviewOpen(true);
            }}
            aria-label={t("Open in KodBot")}
            title={t("Open in KodBot")}
            className="group relative block h-[220px] cursor-zoom-in overflow-hidden bg-white focus:outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-accent"
          >
            <iframe
              src={url}
              title={page.title}
              data-kodbot-page
              data-kodbot-bot={page.botId}
              sandbox={PAGE_IFRAME_SANDBOX}
              referrerPolicy="no-referrer"
              loading="lazy"
              tabIndex={-1}
              className="pointer-events-none h-full w-full border-0 bg-white"
            />
            <span className="pointer-events-none absolute inset-0 flex items-center justify-center bg-black/0 opacity-0 transition-opacity group-hover:bg-black/20 group-hover:opacity-100 group-focus-visible:bg-black/20 group-focus-visible:opacity-100">
              <span className="rounded-full bg-card/95 px-3 py-1.5 text-[12px] font-medium text-ink shadow-lg">
                {t("Open in KodBot")}
              </span>
            </span>
          </div>
        </div>
      </div>

      {previewOpen &&
        createPortal(
          <div
            className="fixed inset-0 z-[80] flex items-center justify-center bg-black/65 p-4 backdrop-blur-sm"
            onMouseDown={(event) => event.target === event.currentTarget && setPreviewOpen(false)}
          >
            <div
              role="dialog"
              aria-modal="true"
              aria-label={page.title}
              className="flex h-[min(860px,90vh)] w-full max-w-[1100px] flex-col overflow-hidden rounded-2xl border border-hairline/60 bg-panel shadow-2xl"
            >
              <header className="flex items-center gap-3 border-b border-hairline/40 px-4 py-3">
                <FileCode2 size={16} className="shrink-0 text-accent" />
                <div className="min-w-0 flex-1">
                  <div className="truncate text-[14px] font-semibold text-ink">{page.title}</div>
                  <div className="truncate font-mono text-[10.5px] text-ink-secondary">{page.name}</div>
                </div>
                <button
                  onClick={() => setPreviewOpen(false)}
                  className="rounded-lg p-2 text-ink-secondary hover:bg-raised hover:text-ink"
                  aria-label={t("Close page")}
                  title={t("Close page")}
                >
                  <X size={17} />
                </button>
              </header>
              <iframe
                src={url}
                title={page.title}
                data-kodbot-page
                data-kodbot-bot={page.botId}
                sandbox={PAGE_IFRAME_SANDBOX}
                referrerPolicy="no-referrer"
                className="min-h-0 flex-1 border-0 bg-white"
              />
            </div>
          </div>,
          document.body,
        )}
    </>
  );
}

function StreamingBubble({ text }: { text: string }) {
  // markdown re-parses on a deferred value: when tokens arrive faster than
  // the parser keeps up, React lags the parse instead of janking the frame
  const deferred = useDeferredValue(text);
  return (
    <div className="flex w-full justify-start">
      <div className="max-w-[70%] rounded-2xl bg-card px-4 py-2.5 text-[15px] leading-relaxed text-ink">
        <MessageBoundary fallbackText={deferred}>
          <ChatMarkdown text={deferred} streaming />
        </MessageBoundary>
        <span className="animate-caret ml-0.5 inline-block h-[14px] w-[2px] bg-ink align-middle" />
      </div>
    </div>
  );
}

/** "Working for 12s" that ticks by mutating textContent on an interval —
 * no React commit per second while a turn streams (upstream trick). */
function WorkingTimer({ since }: { since: number }) {
  const { t } = useI18n();
  const ref = useRef<HTMLSpanElement>(null);
  useEffect(() => {
    const tick = () => {
      if (ref.current) {
        ref.current.textContent = t("Working for {seconds}s", {
          seconds: Math.max(0, Math.round((Date.now() - since) / 1000)),
        });
      }
    };
    tick();
    const timer = setInterval(tick, 1000);
    return () => clearInterval(timer);
  }, [since, t]);
  return <span ref={ref} className="text-[12.5px] text-ink-secondary" />;
}

const PROGRESS_META = {
  thinking: { icon: Brain, label: "Thinking…" },
  searching: { icon: Search, label: "Searching…" },
  reading: { icon: BookOpen, label: "Reading…" },
  writing: { icon: FileCode2, label: "Writing a file…" },
  editing: { icon: Pencil, label: "Editing…" },
  running: { icon: Terminal, label: "Running a command…" },
  asking: { icon: MessageCircle, label: "Asking the team…" },
  computer: { icon: Monitor, label: "Using the computer…" },
  "writing-text": { icon: PenLine, label: "Writing…" },
  working: { icon: Loader2, label: "Working…" },
} satisfies Record<ProgressAction, { icon: typeof Brain; label: string }>;

/** A one-shot delay for the moments between a settled sentence and the next
 * tool call. The server ends a turn in a few frames; waiting briefly keeps
 * the status from flashing on and off under every completed paragraph while
 * still explaining a real pause in a longer turn. */
function useSettledDelay(active: boolean, delay = 900): boolean {
  const [elapsed, setElapsed] = useState(false);
  useEffect(() => {
    if (!active) {
      setElapsed(false);
      return;
    }
    const timer = setTimeout(() => setElapsed(true), delay);
    return () => clearTimeout(timer);
  }, [active, delay]);
  return elapsed;
}

/** The calm view's single progress line: one human action, a small motion
 * cue, and a timer — never the raw tool stream or the model's reasoning.
 *
 * It stays mounted for the whole busy turn, including after a sentence lands
 * and while the model waits for its next tool, so the process never collapses
 * into a lone blinking caret. Developer mode renders the full detail instead. */
function LiveStatus({
  messages,
  since,
  streaming,
  reasoning,
}: {
  messages: Message[];
  since: number;
  streaming?: string;
  reasoning?: string;
}) {
  const { t } = useI18n();
  const lastMessage = messages.at(-1);
  const settledText = !streaming && lastMessage?.role === "bot" && lastMessage.kind === "text";
  const showSettled = useSettledDelay(settledText);

  // A streaming string is a live text block; if deltas stop, fall back to the
  // latest tool/thinking beat. The tick re-evaluates that pause without
  // committing the transcript (this subtree is tiny).
  const lastDelta = useRef({ text: streaming ?? "", at: Date.now() });
  useEffect(() => {
    if ((streaming ?? "") !== lastDelta.current.text) {
      lastDelta.current = { text: streaming ?? "", at: Date.now() };
    }
  }, [streaming]);
  const [, setTick] = useState(0);
  useEffect(() => {
    const timer = setInterval(() => setTick((tick) => tick + 1), 1000);
    return () => clearInterval(timer);
  }, []);

  // An activity older than the last settled sentence describes work the bot
  // has already moved past; showing it would label fresh text with a stale
  // tool. Newer activity is the current beat.
  let lastTextAt = since - 1;
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    const message = messages[index];
    if (message.role === "bot" && message.kind === "text") {
      lastTextAt = message.at;
      break;
    }
  }
  const latest = latestProgress(messages, since);
  const activity = latest && latest.at > lastTextAt ? latest : undefined;
  const writing = Boolean(streaming) && Date.now() - lastDelta.current.at < 1500;
  const action = progressAction(activity, { writing, reasoning: Boolean(reasoning) });
  const { icon: Icon, label } = PROGRESS_META[action];

  if (settledText && !showSettled) return null;

  return (
    <div className="flex justify-start" role="status">
      <div className="flex max-w-[560px] items-center gap-2 rounded-full border border-hairline/40 bg-raised/60 py-1.5 pl-1.5 pr-3 text-[13px] text-ink-secondary">
        <span
          key={action}
          className="relative flex size-6 shrink-0 animate-pop-in items-center justify-center rounded-full bg-accent/15 text-accent"
        >
          <span aria-hidden className="absolute inset-0 animate-status-ping rounded-full border border-accent/40" />
          <Icon size={13} className={action === "working" ? "animate-spin" : undefined} />
        </span>
        <span key={`${action}-label`} className="min-w-0 animate-pop-in truncate">
          <span className="thinking-shimmer animate-shimmer">{t(label)}</span>
        </span>
        <span aria-hidden className="flex items-end gap-[3px] pb-px">
          <span className="size-1 animate-bounce rounded-full bg-ink-secondary/70 [animation-delay:0ms]" />
          <span className="size-1 animate-bounce rounded-full bg-ink-secondary/70 [animation-delay:150ms]" />
          <span className="size-1 animate-bounce rounded-full bg-ink-secondary/70 [animation-delay:300ms]" />
        </span>
        <span className="shrink-0 border-l border-hairline/30 pl-2">
          <WorkingTimer since={since} />
        </span>
      </div>
    </div>
  );
}

/** The settled transcript, memoized as one unit: during streaming every
 * frame re-renders ChatView, but all of these props keep their identity
 * (bot/messages only change on real message events), so the whole list —
 * every markdown tree, every code block — bails out of React work and only
 * the streaming tail below it commits. This is the t3code structural-sharing
 * idea at component granularity. */
const MessagesList = memo(function MessagesList({
  bot,
  messages,
  editingId,
  lastBotTextId,
  canRetryLast,
  engine,
  devMode,
  onStartEdit,
  onCancelEdit,
  onSubmitEdit,
  onRegenerate,
  onReply,
  onForward,
}: {
  bot: Bot;
  messages: Message[];
  editingId: string | null;
  lastBotTextId: string | undefined;
  canRetryLast: boolean;
  /** This bot's engine, for rendering setup help on a `setup` error. */
  engine: InstanceInfo | undefined;
  /** Developer mode shows every tool chip; the calm view keeps the process
   * to one human progress line and hides raw tool detail. */
  devMode: boolean;
  onStartEdit: (id: string) => void;
  onCancelEdit: () => void;
  onSubmitEdit: (id: string, text: string) => void;
  onRegenerate: () => void;
  onReply: (message: Message) => void;
  onForward: (message: Message) => void;
}) {
  const { dispatch } = useStore();
  const { t } = useI18n();
  // An empty task is not a lost conversation: the bot may have other tasks
  // with transcripts. Show them here so nobody has to discover the task
  // picker in the header while staring at a blank chat.
  const otherTasks = (bot.tasks ?? []).filter((task) => task.threadId !== bot.threadId && !task.archivedAt).slice(0, 6);
  return (
    <>
      {messages.length === 0 && !bot.busy && (
        <div className="flex flex-1 flex-col items-center justify-center gap-3 py-24 text-center">
          <CrewAvatar color={bot.color} shape={bot.mascotShape} role={displayRole(bot)} state="idle" size={64} motion="none" motionKey={0} />
          <RenameTitle
            value={bot.name}
            onCommit={(name) => dispatch({ type: "updateBot", botId: bot.id, patch: { name } })}
            className="text-[17px] font-semibold text-ink"
            inputClassName="rounded bg-inset px-1.5 py-0.5 text-center text-[17px] font-semibold"
          />
          <div className="max-w-[360px] text-[14px] text-ink-secondary">
            {bot.description || t("Send a message to start the conversation.")}
          </div>
          {otherTasks.length > 0 && (
            <div className="mt-2 w-full max-w-[420px] text-left">
              <div className="mb-1.5 text-[11px] font-medium uppercase tracking-wide text-ink-secondary">
                {t("Other tasks")}
              </div>
              <div className="flex flex-col gap-1">
                {otherTasks.map((task) => (
                  <button
                    key={task.threadId}
                    type="button"
                    onClick={() => dispatch({ type: "switchTask", botId: bot.id, threadId: task.threadId })}
                    title={t("Open task")}
                    className="flex items-center justify-between gap-3 rounded-lg border border-hairline/40 bg-raised/40 px-3 py-2 text-left hover:bg-raised"
                  >
                    <span className="min-w-0 truncate text-[12.5px] text-ink">{task.title}</span>
                    <span className="shrink-0 text-[11px] text-ink-secondary">{formatTime(task.createdAt)}</span>
                  </button>
                ))}
              </div>
            </div>
          )}
        </div>
      )}
      {messages.map((m, i) => {
        const prev = messages[i - 1];
        const newDay = !prev || new Date(prev.at).toDateString() !== new Date(m.at).toDateString();
        const row = (() => {
          switch (m.kind) {
            case "connector":
              return m.connector ? <ConnectorCard botId={bot.id} threadId={bot.threadId} message={m} /> : null;
            case "options":
              // a live permission ask gets the approval box; questions and
              // the onboarding quiz keep the list card
              return m.card?.requestId && m.card.tool ? (
                <ApprovalCard bot={bot} message={m} />
              ) : (
                <OptionCard botId={bot.id} message={m} />
              );
            case "activity":
              // a failed turn is an error, not a tool run — render it as one
              if (m.tool?.name.startsWith("error:")) {
                return (
                  <ErrorRow
                    message={m.tool.name.slice(6).trim()}
                    onRetry={m.id === messages.at(-1)?.id && canRetryLast ? onRegenerate : undefined}
                    setupInstance={m.tool.setup ? engine : undefined}
                  />
                );
              }
              if (!shouldShowActivity(m, devMode)) return null;
              return <ActivityChip message={m} />;
            case "screen":
              return m.png ? <ScreenFrame png={m.png} mime={m.mime} /> : null;
            case "page":
              return m.page ? <PageArtifactCard page={m.page} /> : null;
            default:
              return (
                <>
                  <Bubble
                    bot={bot}
                    message={m}
                    editing={editingId === m.id}
                    isLastBotText={m.id === lastBotTextId}
                    onStartEdit={() => onStartEdit(m.id)}
                    onCancelEdit={onCancelEdit}
                    onSubmitEdit={(text) => onSubmitEdit(m.id, text)}
                    onRegenerate={onRegenerate}
                    onReply={onReply}
                    onForward={onForward}
                  />
                  {/* an automation report can carry the page it wrote; the
                      card belongs under the summary, not in a separate task */}
                  {m.page && <PageArtifactCard page={m.page} />}
                </>
              );
          }
        })();
        if (!row) return null;
        return (
          <div key={m.id} className="contents" data-mid={m.id}>
            {newDay && <DaySeparator at={m.at} />}
            {row}
          </div>
        );
      })}
    </>
  );
});

export function ChatView({ bot }: { bot: Bot }) {
  const { state, dispatch } = useStore();
  const { t } = useI18n();
  const devMode = useDeveloperMode();
  const scrollRef = useRef<HTMLDivElement>(null);

  const stream = useStreaming();
  const streaming = stream.streaming[bot.threadId];
  const reasoning = stream.reasoning[bot.threadId];
  const provisioning = state.provisioning[bot.id];
  const mascotMotion = state.mascotMotion?.botId === bot.id ? state.mascotMotion : null;

  // only the active branch is rendered; forks stay reachable via ‹ › nav
  const messages = useMemo(() => visibleMessages(bot), [bot]);

  // Windowed transcript: only a tail of the thread mounts (screenshots make
  // full threads DOM-heavy). The boundary is anchored per bot+task; a
  // render-phase reset re-tails it on switch so the old thread's boundary
  // never flashes into the new one. Everything derived below (lastBotTextId,
  // lastUserMessage, working dots) stays computed from the FULL list.
  const transcriptKey = `${bot.id}:${bot.threadId}`;
  const [transcriptWindow, setTranscriptWindow] = useState<{
    key: string;
    start: number;
    end: number | null;
  }>(() => ({
    key: transcriptKey,
    start: tailWindowStart(messages.length),
    end: null,
  }));
  if (transcriptWindow.key !== transcriptKey) {
    setTranscriptWindow({ key: transcriptKey, start: tailWindowStart(messages.length), end: null });
  }
  const {
    visible: windowedMessages,
    hiddenCount,
    laterCount,
    startIndex,
    endIndex,
  } = useMemo(
    () => resolveTranscriptWindow(messages, transcriptWindow.start, TRANSCRIPT_WINDOW_SIZE, transcriptWindow.end),
    [messages, transcriptWindow.start, transcriptWindow.end],
  );

  const lastBotTextId = useMemo(
    () => [...messages].reverse().find((m) => m.role === "bot" && m.kind === "text")?.id,
    [messages],
  );

  // one message at a time may be in edit mode
  const [editingId, setEditingId] = useState<string | null>(null);
  useEffect(() => setEditingId(null), [bot.id]);
  // The message the next send answers. A task switch starts a new context.
  const [replyTo, setReplyTo] = useState<Message | null>(null);
  useEffect(() => setReplyTo(null), [bot.id, bot.threadId]);
  const [forwarding, setForwarding] = useState<Message | null>(null);
  useEffect(() => setForwarding(null), [bot.id, bot.threadId]);
  // stable handler identities — MessagesList is memo'd on them
  const startEdit = useCallback((id: string) => setEditingId(id), []);
  const cancelEdit = useCallback(() => setEditingId(null), []);
  const submitEdit = useCallback(
    (messageId: string, text: string) => {
      setEditingId(null); // closes the editor first — a double Enter can't fork twice
      dispatch({ type: "editMessage", botId: bot.id, messageId, text });
    },
    [bot.id, dispatch],
  );
  const lastUserMessage = useMemo(() => latestUserPrompt(messages), [messages]);
  const activeEngine = useMemo(
    () => state.instances.find((instance) => instance.instanceId === bot.modelSelection.instanceId),
    [state.instances, bot.modelSelection.instanceId],
  );
  // OpenCode ships with the app, so "installed but not signed in" is the
  // normal first-run state on a fresh Windows machine. Show the one-time
  // sign-in next to the conversation instead of letting the first send fail.
  const engineNeedsSignIn =
    activeEngine?.snapshot.state === "available" &&
    activeEngine.snapshot.authenticated === false &&
    !activeEngine.snapshot.freeAccess;
  // regenerate = fork the last user message with the same text — reuses the
  // existing branch machinery, so the old answer stays reachable via ‹ ›
  const regenerate = useCallback(() => {
    if (lastUserMessage?.text && !bot.busy) {
      dispatch({ type: "editMessage", botId: bot.id, messageId: lastUserMessage.id, text: lastUserMessage.text });
    }
  }, [lastUserMessage, bot.busy, bot.id, dispatch]);

  // Scroll pinning: follow the bottom while the user hasn't scrolled away.
  // Follow breaks ONLY on an upward user gesture (wheel/touch), never on
  // scroll position checks — streamed content growth flickers "at bottom"
  // false for a frame, and breaking there kills follow permanently
  // (upstream-verified failure). Scrolling back to the end re-arms it.
  const [follow, setFollow] = useState(true);
  const followRef = useRef(true);
  const previousScrollTop = useRef(0);
  const touchY = useRef(0);

  const setBottomFollow = useCallback((next: boolean) => {
    followRef.current = next;
    setFollow(next);
  }, []);

  useEffect(() => setBottomFollow(true), [bot.id, setBottomFollow]);

  // A search result may be hundreds of rows before the mounted tail. Open a
  // bounded window around it first; useFocusMessage then scrolls and flashes
  // the row after React commits that window.
  const appliedFocus = useRef<number | null>(null);
  useEffect(() => {
    const focus = state.focusMessage;
    if (!focus || focus.consumed || focus.threadId !== bot.threadId || appliedFocus.current === focus.nonce) return;
    const targetIndex = messages.findIndex((message) => message.id === focus.messageId);
    if (targetIndex < 0) return;
    appliedFocus.current = focus.nonce;
    const range = focusWindowRange(messages.length, targetIndex);
    setBottomFollow(false);
    setTranscriptWindow({ key: transcriptKey, start: range.start, end: range.end });
  }, [bot.threadId, messages, setBottomFollow, state.focusMessage, transcriptKey]);
  useFocusMessage(bot.threadId, messages.length > 0);

  // deps track the FULL messages.length, so expanding the window (which only
  // changes windowedMessages) can never re-trigger this bottom scrollTo
  useEffect(() => {
    const el = scrollRef.current;
    if (!el || !followRef.current) return;
    el.scrollTo({ top: el.scrollHeight });
    previousScrollTop.current = el.scrollTop;
  }, [bot.id, messages.length, streaming, reasoning, bot.busy, follow]);

  // The composer grows (queued-message bar, attachments, approval panel)
  // without changing the transcript. If the reader is following the bottom,
  // keep the latest thinking/actions visible instead of letting the shorter
  // viewport clip them.
  useEffect(() => {
    const el = scrollRef.current;
    if (!el || !follow) return;
    const observer = new ResizeObserver(() => {
      if (!followRef.current) return;
      el.scrollTo({ top: el.scrollHeight });
      previousScrollTop.current = el.scrollTop;
    });
    observer.observe(el);
    return () => observer.disconnect();
  }, [follow]);

  // Expanding prepends rows: capture the height first, then after the commit
  // shift scrollTop by the growth so the message under the cursor stays put
  // (browser scroll anchoring is disabled on this container).
  const preExpandHeight = useRef<number | null>(null);
  const showEarlier = () => {
    preExpandHeight.current = scrollRef.current?.scrollHeight ?? null;
    // expanding means reading scrollback — never let a mid-expand stream
    // event pin the viewport back to the bottom
    setBottomFollow(false);
    const start = expandWindowStart(startIndex);
    setTranscriptWindow((w) => ({ ...w, start }));
  };
  useLayoutEffect(() => {
    const el = scrollRef.current;
    if (preExpandHeight.current === null || !el) return;
    el.scrollTop += el.scrollHeight - preExpandHeight.current;
    preExpandHeight.current = null;
    // keep the resume-follow heuristic from reading the restore as a
    // downward user scroll
    previousScrollTop.current = el.scrollTop;
  }, [transcriptWindow.start]);

  const showLater = () => {
    setBottomFollow(false);
    const nextEnd = Math.min(messages.length, endIndex + TRANSCRIPT_WINDOW_SIZE);
    setTranscriptWindow((w) => ({ ...w, end: nextEnd >= messages.length ? null : nextEnd }));
  };

  // keyboard is a scroll gesture too (upstream lesson): PageUp/Home break
  // follow like an upward wheel; the at-end onScroll check re-arms it
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key === "PageUp" || (e.key === "Home" && !(e.target instanceof HTMLTextAreaElement))) {
        setBottomFollow(false);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [setBottomFollow]);

  const atEnd = () => {
    const el = scrollRef.current;
    return !el || el.scrollHeight - el.scrollTop - el.clientHeight < BOTTOM_FOLLOW_THRESHOLD;
  };
  const jumpToLatest = () => {
    setBottomFollow(true);
    setTranscriptWindow({ key: transcriptKey, start: tailWindowStart(messages.length), end: null });
    requestAnimationFrame(() => {
      scrollRef.current?.scrollTo({ top: scrollRef.current.scrollHeight, behavior: "smooth" });
    });
  };

  // Frameless windows (Windows overlay, Linux custom controls) use the
  // header as the drag strip: clear room at the top-right for the buttons.
  const customChrome = window.ogb?.platform === "win32" || Boolean(window.ogb?.windowControls);
  const drag = customChrome ? ({ WebkitAppRegion: "drag" } as React.CSSProperties) : undefined;
  const noDrag = customChrome ? ({ WebkitAppRegion: "no-drag" } as React.CSSProperties) : undefined;

  return (
    <main className="relative flex h-full min-w-0 flex-1 flex-col bg-app">
      {/* Call mode covers the thread while the bot is on the line */}
      <CallOverlay bot={bot} />
      {/* Header */}
      <div
        className={cn(
          "flex items-center justify-between px-5 py-3",
          // Room for the drawer button, which overlays this corner below md.
          "pl-11 md:pl-5",
          customChrome && "pr-[148px]",
        )}
        style={drag}
      >
        <div className="flex min-w-0 items-center gap-2.5 rounded-lg px-1.5 py-1" style={noDrag}>
          <button
            onClick={() => dispatch({ type: "toggleSettings" })}
            className="flex shrink-0 items-center rounded-lg p-0.5 hover:bg-raised/50"
            title={t("Bot settings")}
          >
            <CrewAvatar
              color={bot.color}
              shape={bot.mascotShape}
              role={displayRole(bot)}
              state={stateForBot({ ...bot, messages })}
              size={28}
              motion={mascotMotion?.kind ?? "none"}
              motionKey={mascotMotion?.nonce ?? 0}
            />
          </button>
          <RenameTitle
            value={bot.name}
            onCommit={(name) => dispatch({ type: "updateBot", botId: bot.id, patch: { name } })}
            className="truncate text-[15px] font-semibold text-ink"
            inputClassName="max-w-[220px] rounded bg-inset px-1.5 py-0.5 text-[15px] font-semibold"
          />
          {bot.chiefOfStaff && (
            <span className="flex items-center gap-1 rounded-full bg-accent/12 px-2 py-0.5 text-[11px] font-medium text-accent">
              <Crown size={11} /> {t("Chief of Staff")}
            </span>
          )}
          {bot.busy && <Loader2 size={14} className="animate-spin text-ink-secondary" />}
        </div>
        <div className="flex items-center gap-2" style={noDrag}>
          {bot.busy && (
            <button
              onClick={() => dispatch({ type: "interrupt", botId: bot.id })}
              className="flex items-center gap-1.5 rounded-full border border-hairline/40 bg-raised/60 px-2.5 py-1 text-[13px] text-ink-secondary hover:bg-raised hover:text-ink"
              title={t("Stop this turn")}
            >
              <Square size={12} className="fill-current" />
              {t("Stop")}
            </button>
          )}
          <TaskPicker bot={bot} />
          {devMode && <UsageChip bot={bot} />}
          {devMode && <WorkingFolderChip bot={bot} />}
          <ModelPicker bot={bot} />
          <CallButton bot={bot} />
          <button
            onClick={() => dispatch({ type: "toggleComputer" })}
            className={cn(
              "rounded-md p-1.5 hover:bg-raised",
              state.computerOpen ? "text-accent" : "text-ink-secondary hover:text-ink",
            )}
            title={t("Bot's computer")}
          >
            <Monitor size={18} />
          </button>
          {devMode && (
            <button
              onClick={() => dispatch({ type: "toggleInspector" })}
              aria-label={t("Inspector")}
              aria-pressed={state.inspectorOpen}
              className={cn(
                "rounded-md p-1.5 hover:bg-raised",
                state.inspectorOpen ? "text-accent" : "text-ink-secondary hover:text-ink",
              )}
              title={t("Inspector — runtime events and raw protocol for this thread")}
            >
              <Bug size={18} />
            </button>
          )}
        </div>
      </div>

      {/* Error banner */}
      {state.error && (
        <div className="mx-auto w-full max-w-[900px] px-5">
          <div className="mb-2 rounded-lg border border-danger/30 bg-danger/10 px-3 py-2 text-[13px] text-danger">
            {state.error}
          </div>
        </div>
      )}

      {/* Messages */}
      <div
        ref={scrollRef}
        className="flex-1 overflow-y-auto px-5 [overflow-anchor:none]"
        onWheel={(e) => {
          if (e.deltaY < 0) setBottomFollow(false);
          else if (atEnd()) setBottomFollow(true);
        }}
        onTouchStart={(e) => (touchY.current = e.touches[0]?.clientY ?? 0)}
        onTouchMove={(e) => {
          const y = e.touches[0]?.clientY ?? 0;
          if (y > touchY.current + 4) setBottomFollow(false);
          else if (atEnd()) setBottomFollow(true);
        }}
        onScroll={() => {
          const el = scrollRef.current;
          if (!el) return;
          const scrollTop = el.scrollTop;
          const resume = shouldResumeBottomFollow({
            following: followRef.current,
            previousScrollTop: previousScrollTop.current,
            scrollTop,
            distanceFromBottom: el.scrollHeight - scrollTop - el.clientHeight,
          });
          previousScrollTop.current = scrollTop;
          if (resume) setBottomFollow(true);
        }}
      >
        <div
          className="mx-auto flex max-w-[900px] flex-col gap-3 pb-4"
          role="log"
          aria-live="polite"
          aria-label={t("Conversation with {name}", { name: bot.name })}
        >
          {hiddenCount > 0 && (
            <div className="flex justify-center pt-2">
              <button
                onClick={showEarlier}
                className="rounded-full border border-hairline/40 bg-panel px-3 py-1 text-[12.5px] text-ink-secondary hover:bg-raised hover:text-ink"
              >
                {t("Show earlier messages ({count} more)", { count: hiddenCount })}
              </button>
            </div>
          )}
          {engineNeedsSignIn && activeEngine && (
            <div className="rounded-xl border border-warning/30 bg-warning/10 p-3.5">
              <div className="text-[13.5px] font-semibold text-ink">{t("Finish OpenCode sign-in to start")}</div>
              <p className="mt-1 text-[12.5px] leading-relaxed text-ink-secondary">
                {t(
                  "OpenCode is included with KodBot, but it needs your account sign-in once. No separate installation is required.",
                )}
              </p>
              <EngineSetup instance={activeEngine} className="mt-2" />
            </div>
          )}
          <MessagesList
            bot={bot}
            messages={windowedMessages}
            editingId={editingId}
            lastBotTextId={lastBotTextId}
            canRetryLast={!bot.busy && Boolean(lastUserMessage)}
            engine={activeEngine}
            devMode={devMode}
            onStartEdit={startEdit}
            onCancelEdit={cancelEdit}
            onSubmitEdit={submitEdit}
            onRegenerate={regenerate}
            onReply={setReplyTo}
            onForward={setForwarding}
          />
          {laterCount > 0 && (
            <div className="flex justify-center">
              <button
                onClick={showLater}
                className="rounded-full border border-hairline/40 bg-panel px-3 py-1 text-[12.5px] text-ink-secondary hover:bg-raised hover:text-ink"
              >
                {t("Show later messages ({count} more)", { count: laterCount })}
              </button>
            </div>
          )}
          {provisioning && (
            <div className="flex justify-start">
              <div className="flex items-center gap-2 rounded-full border border-hairline/40 bg-panel px-3 py-1.5 text-[13px] text-ink-secondary">
                <Loader2 size={13} className="animate-spin" />
                {t("Setting up this bot's computer…")}
              </div>
            </div>
          )}
          {devMode && reasoning && bot.busy && (
            <ThinkingStrip text={reasoning} active={!streaming} defaultOpen />
          )}
          {streaming && <StreamingBubble text={streaming} />}
          {devMode ? (
            !streaming && showWorkingDots(bot.busy, streaming, messages.at(-1)) ? (
              <div className="flex justify-start">
                <div className="flex items-center gap-2.5 rounded-2xl bg-raised px-4 py-3">
                  <span className="flex items-center gap-1.5">
                    <span className="size-1.5 animate-bounce rounded-full bg-ink-secondary [animation-delay:0ms]" />
                    <span className="size-1.5 animate-bounce rounded-full bg-ink-secondary [animation-delay:150ms]" />
                    <span className="size-1.5 animate-bounce rounded-full bg-ink-secondary [animation-delay:300ms]" />
                  </span>
                  <WorkingTimer since={lastUserMessage?.at ?? Date.now()} />
                </div>
              </div>
            ) : null
          ) : bot.busy ? (
            <LiveStatus
              messages={messages}
              since={lastUserMessage?.at ?? Date.now()}
              streaming={streaming}
              reasoning={reasoning}
            />
          ) : null}
        </div>
      </div>

      {/* Reading scrollback — one tap back to the end, streaming or not */}
      {!follow && (
        <button
          onClick={jumpToLatest}
          aria-label={t("Jump to latest messages")}
          className="animate-pop-in absolute bottom-24 left-1/2 z-10 flex -translate-x-1/2 items-center gap-1.5 rounded-full border border-hairline/40 bg-raised px-3 py-1.5 text-[12.5px] text-ink shadow-lg hover:bg-raised-hover"
        >
          <ArrowDown size={13} /> {t("Jump to latest")}
        </button>
      )}

      {/* keyed by bot: a draft belongs to the conversation it was typed in,
          so switching bots starts from an empty composer instead of carrying
          the previous bot's half-written message over. ArrowUp-to-edit is
          gated on busy like the pencil button — editing rewinds the thread,
          which a live turn forbids (the server 409s it). */}
      <Composer
        key={bot.id}
        bot={bot}
        replyTo={replyTo}
        onClearReply={() => setReplyTo(null)}
        onEditLast={lastUserMessage && !bot.busy ? () => setEditingId(lastUserMessage.id) : undefined}
      />
      {forwarding && (
        <ForwardDialog
          sourceThreadId={bot.threadId}
          excludeBotId={bot.id}
          message={forwarding}
          onClose={() => setForwarding(null)}
        />
      )}

    </main>
  );
}

/** What the open task has spent — quiet until the first turn settles.
 * Click opens the bot's settings, where the Usage card has the breakdown. */
function UsageChip({ bot }: { bot: Bot }) {
  const { state, dispatch } = useStore();
  const usage = bot.tasks?.find((t) => t.threadId === bot.threadId)?.usage;
  const text = usage ? usageChip(usage) : "";
  if (!usage || !text) return null;
  const billing = state.instances.find((i) => i.instanceId === bot.modelSelection.instanceId)?.snapshot.billing;
  const detail = [
    `${usage.turns} turn${usage.turns === 1 ? "" : "s"}`,
    `${formatTokens(usage.input)} in · ${formatTokens(usage.output)} out`,
    typeof usage.costUsd === "number" ? `${formatUsd(usage.costUsd)} ${costCaption(billing)}` : null,
  ]
    .filter(Boolean)
    .join("\n");
  return (
    <button
      onClick={() => dispatch({ type: "toggleSettings", open: true })}
      className="rounded-full border border-hairline/40 bg-raised/60 px-2.5 py-1 text-[12px] tabular-nums text-ink-secondary hover:bg-raised hover:text-ink"
      title={detail}
    >
      {text}
    </button>
  );
}

/** The folder this task's tools run in — quiet unless it's somewhere other
 * than home. Shows the pinned task folder when there is one, else the bot's
 * folder a first turn would pin. Click opens bot settings to change it. */
function WorkingFolderChip({ bot }: { bot: Bot }) {
  const { dispatch } = useStore();
  const { t } = useI18n();
  const task = bot.tasks?.find((t) => t.threadId === bot.threadId);
  const folder = task?.cwd === undefined ? bot.cwd : (task.cwd ?? undefined);
  if (!folder) return null;
  const name = folder.replace(/[\\/]+$/, "").split(/[\\/]/).pop() || folder;
  return (
    <button
      onClick={() => dispatch({ type: "toggleSettings", open: true })}
      className="flex max-w-[180px] items-center gap-1.5 rounded-full border border-hairline/40 bg-raised/60 px-2.5 py-1 text-[12.5px] text-ink-secondary hover:bg-raised hover:text-ink"
      title={t("Working folder: {folder}", { folder })}
    >
      <Folder size={12} />
      <span className="truncate font-mono">{name}</span>
    </button>
  );
}

function SaveKnowledgeButton({ bot, message }: { bot: Bot; message: Message }) {
  const { state } = useStore();
  const { t } = useI18n();
  const [open, setOpen] = useState(false);
  const [scope, setScope] = useState("global");
  const [title, setTitle] = useState("");
  const [body, setBody] = useState("");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const teams = state.teams;
  const team = teams.find((entry) => entry.memberIds.includes(bot.id) || entry.leaderBotId === bot.id);
  const text = message.text ?? "";

  const start = () => {
    setTitle(text.split(/\r?\n/).find((line) => line.trim())?.replace(/\s+/g, " ").trim().slice(0, 80) ?? "");
    setBody(text);
    setScope("global");
    setError(null);
    setOpen(true);
  };

  const save = async () => {
    if (!title.trim() || !body.trim() || saving) return;
    setSaving(true);
    setError(null);
    try {
      const data = (await api("/api/knowledge")) as {
        global: { core: string; topics: Array<Record<string, unknown>> };
        teams: Array<{ id: string; book: { core: string; topics: Array<Record<string, unknown>> } }>;
      };
      const book = scope === "global" ? data.global : data.teams.find((entry) => entry.id === scope)?.book;
      if (!book) throw new Error(t("That team no longer exists."));
      const topics = [...book.topics, { title: title.trim(), body: body.trim() }];
      const path = scope === "global" ? "/api/knowledge/global" : `/api/knowledge/teams/${scope}`;
      await api(path, { method: "PUT", body: JSON.stringify({ core: book.core, topics }) });
      setOpen(false);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : String(cause));
    } finally {
      setSaving(false);
    }
  };

  return (
    <>
      <button
        onClick={start}
        aria-label={t("Save to knowledge")}
        title={t("Save to knowledge")}
        className="rounded-md p-1.5 text-ink-secondary opacity-0 transition-opacity hover:bg-raised hover:text-ink focus-visible:opacity-100 group-hover:opacity-100 group-focus-within:opacity-100"
      >
        <BookOpen size={14} />
      </button>
      {open &&
        createPortal(
          <div className="fixed inset-0 z-[70] flex items-center justify-center bg-black/55 p-4 backdrop-blur-[2px]">
            <div className="w-full max-w-[620px] rounded-2xl border border-hairline/50 bg-panel p-5 shadow-2xl">
              <div className="text-[16px] font-semibold text-ink">{t("Save this to shared knowledge?")}</div>
              <div className="mt-1 text-[12.5px] leading-relaxed text-ink-secondary">
                {t("A person decides what becomes durable company or team knowledge. Secrets never belong here.")}
              </div>
              <div className="mt-3 flex flex-wrap gap-2">
                <button
                  onClick={() => setScope("global")}
                  className={scope === "global" ? "rounded-full bg-accent px-3 py-1.5 text-[12px] font-medium text-white" : "rounded-full bg-raised px-3 py-1.5 text-[12px] text-ink-secondary"}
                >
                  {t("All bots")}
                </button>
                {team && (
                  <button
                    onClick={() => setScope(team.id)}
                    className={scope === team.id ? "rounded-full bg-accent px-3 py-1.5 text-[12px] font-medium text-white" : "rounded-full bg-raised px-3 py-1.5 text-[12px] text-ink-secondary"}
                  >
                    {team.name}
                  </button>
                )}
              </div>
              <label className="mt-3 block text-[12px] text-ink-secondary" htmlFor={`knowledge-title-${message.id}`}>
                {t("Title")}
              </label>
              <input
                id={`knowledge-title-${message.id}`}
                value={title}
                onChange={(event) => setTitle(event.target.value)}
                maxLength={160}
                className="mt-1 w-full rounded-lg border border-hairline/40 bg-inset px-3 py-2 text-[13.5px] text-ink focus:border-hairline focus:outline-none"
              />
              <label className="mt-3 block text-[12px] text-ink-secondary" htmlFor={`knowledge-body-${message.id}`}>
                {t("Text")}
              </label>
              <textarea
                id={`knowledge-body-${message.id}`}
                value={body}
                onChange={(event) => setBody(event.target.value)}
                rows={7}
                className="mt-1 w-full rounded-lg border border-hairline/40 bg-inset px-3 py-2 text-[13px] leading-relaxed text-ink focus:border-hairline focus:outline-none"
              />
              {error && <div className="mt-2 rounded-lg bg-danger/10 px-3 py-2 text-[12px] text-danger">{error}</div>}
              <div className="mt-4 flex justify-end gap-2">
                <button onClick={() => setOpen(false)} className="rounded-lg px-3 py-2 text-[13px] text-ink-secondary hover:bg-raised">
                  {t("Cancel")}
                </button>
                <button
                  onClick={() => void save()}
                  disabled={saving || !title.trim() || !body.trim()}
                  className="rounded-lg bg-accent px-4 py-2 text-[13px] font-medium text-white disabled:opacity-50"
                >
                  {saving ? t("Saving…") : t("Save knowledge")}
                </button>
              </div>
            </div>
          </div>,
          document.body,
        )}
    </>
  );
}
