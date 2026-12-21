// Forward a message from the open conversation to another bot. The server
// resolves the source message by id (so attribution cannot be spoofed), runs
// the target bot with a forwarded preamble, or queues it when the target is
// busy.
import { useEffect, useMemo, useState } from "react";
import { CornerUpRight, Loader2, Search, X } from "lucide-react";

import { api, useStore, type Message } from "@/state/store";
import { useI18n } from "@/lib/i18n";
import { cn } from "@/lib/cn";
import { CrewAvatar } from "./Avatar";
import { displayRole } from "@/lib/mascot";

export function ForwardDialog({
  sourceThreadId,
  excludeBotId,
  message,
  onClose,
}: {
  sourceThreadId: string;
  excludeBotId?: string;
  message: Message;
  onClose: () => void;
}) {
  const { state, dispatch } = useStore();
  const { t } = useI18n();
  const [query, setQuery] = useState("");
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const candidates = useMemo(() => {
    const needle = query.trim().toLowerCase();
    return state.bots
      .filter((bot) => !bot.hidden && bot.id !== excludeBotId)
      .filter((bot) => {
        if (!needle) return true;
        return (
          bot.name.toLowerCase().includes(needle) ||
          (bot.title ?? "").toLowerCase().includes(needle) ||
          (bot.description ?? "").toLowerCase().includes(needle)
        );
      })
      .sort((a, b) => a.name.localeCompare(b.name));
  }, [state.bots, excludeBotId, query]);

  const selected = selectedId ? state.bots.find((bot) => bot.id === selectedId) : undefined;
  const text = message.text ?? "";

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.key === "Escape") onClose();
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [onClose]);

  const submit = async (target = selected) => {
    if (!target || busy) return;
    setBusy(true);
    setError(null);
    try {
      await api(`/api/bots/${encodeURIComponent(target.id)}/forward`, {
        method: "POST",
        body: JSON.stringify({ threadId: sourceThreadId, messageId: message.id, note: note.trim() }),
      });
      dispatch({ type: "select", id: target.id });
      onClose();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : t("Couldn't forward the message."));
    } finally {
      setBusy(false);
    }
  };

  return (
    <div
      className="fixed inset-0 z-[75] flex items-center justify-center bg-black/65 p-4 backdrop-blur-sm"
      onMouseDown={(event) => event.target === event.currentTarget && onClose()}
    >
      <div
        role="dialog"
        aria-modal="true"
        aria-label={t("Forward message")}
        className="flex max-h-[min(720px,90vh)] w-full max-w-[540px] flex-col overflow-hidden rounded-2xl border border-hairline/60 bg-panel shadow-2xl"
      >
        <header className="flex items-start justify-between gap-3 border-b border-hairline/40 px-5 py-4">
          <div className="flex min-w-0 items-start gap-2.5">
            <CornerUpRight size={17} className="mt-0.5 shrink-0 text-accent" />
            <div className="min-w-0">
              <h2 className="text-[15px] font-semibold text-ink">{t("Forward message")}</h2>
              <p className="mt-0.5 text-[12px] leading-relaxed text-ink-secondary">
                {t("Choose a bot to forward this message to. It will see the original message and who wrote it.")}
              </p>
            </div>
          </div>
          <button
            onClick={onClose}
            aria-label={t("Close")}
            className="rounded-lg p-2 text-ink-secondary hover:bg-raised hover:text-ink"
          >
            <X size={17} />
          </button>
        </header>

        <div className="border-b border-hairline/40 px-5 py-3">
          <div className="rounded-lg border-l-2 border-accent/60 bg-black/15 px-3 py-1.5 text-[12px] leading-snug text-ink-secondary">
            <div className="line-clamp-3 whitespace-pre-wrap">{text || t("Message")}</div>
          </div>
        </div>

        <div className="px-5 pt-3">
          <div className="flex items-center gap-2 rounded-lg border border-hairline/40 bg-inset px-2.5 py-2">
            <Search size={13} className="shrink-0 text-ink-secondary" />
            <input
              autoFocus
              value={query}
              onChange={(event) => setQuery(event.target.value)}
              placeholder={t("Search bots…")}
              aria-label={t("Search bots…")}
              className="min-w-0 flex-1 bg-transparent text-[12.5px] text-ink placeholder:text-ink-secondary focus:outline-none"
            />
          </div>
        </div>

        <div className="min-h-0 flex-1 overflow-y-auto px-3 py-2">
          {candidates.length === 0 && (
            <div className="px-3 py-10 text-center text-[12.5px] text-ink-secondary">
              {query.trim() ? t("No bots match “{query}”", { query: query.trim() }) : t("No other bots to forward to.")}
            </div>
          )}
          {candidates.map((bot) => {
            const active = bot.id === selectedId;
            return (
              <button
                key={bot.id}
                type="button"
                onClick={() => setSelectedId(bot.id)}
                onDoubleClick={() => {
                  setSelectedId(bot.id);
                  void submit(bot);
                }}
                className={cn(
                  "flex w-full items-center gap-2.5 rounded-lg px-2.5 py-2 text-left transition-colors",
                  active ? "bg-accent/15" : "hover:bg-raised/60",
                )}
              >
                <CrewAvatar
                  color={bot.color}
                  shape={bot.mascotShape}
                  role={displayRole(bot)}
                  state="idle"
                  size={28}
                  animated={false}
                />
                <span className="min-w-0 flex-1">
                  <span className="flex items-center gap-1.5">
                    <span className="truncate text-[13px] font-medium text-ink">{bot.name}</span>
                    {bot.busy && (
                      <span className="shrink-0 rounded-full bg-raised px-1.5 py-0.5 text-[10px] text-ink-secondary">
                        {t("Working")}
                      </span>
                    )}
                  </span>
                  {(bot.title || bot.description) && (
                    <span className="block truncate text-[11.5px] text-ink-secondary">
                      {bot.title || bot.description}
                    </span>
                  )}
                </span>
                {active && <CornerUpRight size={14} className="shrink-0 text-accent" />}
              </button>
            );
          })}
        </div>

        <footer className="border-t border-hairline/40 px-5 py-3">
          <label className="block text-[11.5px] font-medium text-ink-secondary" htmlFor="forward-note">
            {t("Add a note (optional)")}
          </label>
          <textarea
            id="forward-note"
            value={note}
            onChange={(event) => setNote(event.target.value)}
            maxLength={1_000}
            rows={2}
            placeholder={t("Tell the bot what you want it to do with this message…")}
            className="mt-1.5 w-full resize-none rounded-lg border border-hairline/40 bg-inset px-3 py-2 text-[12.5px] leading-relaxed text-ink placeholder:text-ink-secondary focus:border-accent/60 focus:outline-none"
          />
          {error && <div className="mt-2 text-[12px] text-danger">{error}</div>}
          <div className="mt-3 flex items-center justify-end gap-2">
            <button
              type="button"
              onClick={onClose}
              className="rounded-lg px-3 py-1.5 text-[12.5px] text-ink-secondary hover:bg-raised"
            >
              {t("Cancel")}
            </button>
            <button
              type="button"
              onClick={() => void submit()}
              disabled={!selected || busy}
              className="flex items-center gap-1.5 rounded-lg bg-accent px-3.5 py-1.5 text-[12.5px] font-medium text-white hover:brightness-110 disabled:opacity-40"
            >
              {busy ? <Loader2 size={13} className="animate-spin" /> : <CornerUpRight size={13} />}
              {busy ? t("Forwarding…") : t("Forward")}
            </button>
          </div>
        </footer>
      </div>
    </div>
  );
}
