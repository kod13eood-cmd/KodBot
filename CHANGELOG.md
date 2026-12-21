# KodBot changelog

Dated, user-facing changes. Newest first.

## 2026-12-21 — 0.1.76

- **Bots can read room history:** new `list_rooms` and `read_room` agent tools (backed by internal room endpoints) list every room and `A ⇄ B` channel a bot belongs to and read recent messages from any of them, including the team room by default. Bots no longer have to say they can't see the group chat or ask the user to paste messages.
- **`ask_bot` replies are durable:** each answer is now also stored in the asking bot's transcript (marked as peer text with the channel id), so an interrupted or watchdog-stopped turn no longer loses what the peer answered; the tool output includes the channel reference for `read_room`.
- **Room messages wake every member:** when a room gets a new message or a teammate finishes a room turn, every non-speaking bot member is woken in its own chat with a durable room update, a chip linking to the room and its agents tools, alongside the sender's reply handoff. Automatic wakes stay capped at 12 rounds and reset on a human message.
- Android stays at **0.1.32 (versionCode 33)** — no native changes; the collaboration fixes apply through the harness.

## 2026-12-21 — 0.1.75

- **Long team-room turns no longer die at 5 minutes:** a room turn now shares the normal 30-minute active-work ceiling (with the 20-minute silence watchdog), so a teammate running a multi-minute test suite or headless browser job finishes instead of being interrupted mid-run.
- **Team-room replies come back to the sender:** when a bot posts into its team room and a mentioned teammate replies, the sender is automatically woken in its own chat with the reply (or failure), a link to the room, and the agents tools needed to send the next instruction or report the result. Automatic handoffs pause after 12 consecutive rounds until a human message resets the chain.
- **`ask_bot` waits for real work:** the reply ceiling is now 20 minutes instead of 4, a longer-running peer returns a "still working" note instead of a fake timeout reply, and the agents MCP proxy no longer hits Node fetch's 5-minute headers timeout.
- **Room queue resilience:** a message posted while an interrupted room turn is still settling waits for ownership to clear instead of being dropped as "not dispatched"; room prompts tell teammates replies are delivered automatically and to give a concrete result.
- Android stays at **0.1.32 (versionCode 33)** — no native changes; the team collaboration fixes apply through the harness.

## 2026-12-21 — 0.1.74

- **Forward a message to another bot:** hover a message and press the forward arrow, choose a bot, and optionally add a note. The server copies the original message into that bot's chat with attribution metadata, shows a **Forwarded from @Name** header, switches to the target chat, and starts its turn — or queues behind the current turn when the target is busy. Any bot or room message can be forwarded; a bot's own message cannot be forwarded back to itself.
- **Shared team rooms:** creating a team now also creates its shared room automatically, and bots can post there with the new `post_to_team` tool; mentioning a teammate with `@Name` wakes that teammate in the room, while `team_status` reports the room. A teammate who is busy in another conversation waits for that turn to finish (up to 15 minutes) instead of being skipped.
- **Reliable bot teamwork:** `ask_bot` waits up to 90 seconds for a busy peer before returning a busy note, and `delegate_bot` waits up to 15 minutes for a busy peer instead of cancelling the handoff. Prompted peer turns are told their final reply is returned automatically, so they answer directly instead of complaining that agents tools are missing.
- Android stays at **0.1.32 (versionCode 33)** — no native changes; the team communication improvements apply through the harness.

## 2026-12-20 — 0.1.73

- **Local VM viewer through the gateway:** the gateway now tunnels authenticated WebSocket upgrades for `/api/local-computer/viewer/...` to the user's harness over loopback, with the same Host/Origin checks and cookie/auth stripping as its HTTP proxy. This fixes the Linux desktop app opened against an organization gateway showing the VM preview but failing to connect to VNC. Anonymous, wrong-host/origin, and non-viewer upgrades are rejected.
- **Local VM VNC resilience:** new Local VM images disable TigerVNC's per-IP blacklist (the container's noVNC proxy always appears as `127.0.0.1`, so a few aborted connections could lock the viewer out for everyone). TLS/Origin/Host checks and the VNC password still protect the viewer.
- Android stays at **0.1.32 (versionCode 33)** — no native changes.

## 2026-12-20 — 0.1.72

- **Emergency stop:** pressing **Stop** a second time within 5 seconds while a bot is still working now force-kills the running turn immediately — the engine process tree (CLI, shell commands and child tools) is killed instead of waiting for cooperative cancellation, and messages queued behind the stopped turn no longer auto-start a replacement turn. The first press remains the gentle cancel with a grace period.
- **Stop reaches the turn that is actually running:** interrupting a bot now sweeps every active task thread, busy room and detached routine task, not only the currently selected task — switching tasks while a bot works no longer makes Stop miss the live turn.
- **Runaway-turn ceiling:** a turn that keeps emitting tool events is now stopped after 30 minutes of active work (waiting on your approval doesn't count), and OpenCode tool chips show the real command/path/URL from ACP updates so repeated calls are visible and flagged (“Same call repeated …”) instead of bare tool names.
- **Gateway host matching:** the multi-user gateway compares allowed hosts by hostname regardless of port, so the same host with or without `:8780` (reverse proxy, generated links) no longer returns `403 forbidden host`.
- Android stays at **0.1.32 (versionCode 33)** — no native changes; the Stop improvements apply through the same endpoint.

## 2026-12-20 — 0.1.71

- **Android 0.1.32 (versionCode 33):** the bot 3-dot menu now has the desktop bot actions alongside the existing **Tasks**, **Pages** and **Search in chat**: **Pin / Unpin**, **Make / Remove Chief of Staff** (disabled when the engine cannot coordinate), **Create team / Leave team**, **Mark as Unread**, **Edit Profile** (name, title, description, role, color, shape), **Duplicate**, **Copy conversation ID**, **Archive**, and **Delete** with a confirmation dialog.
- The companion and gateway allowlists gain narrow phone-safe routes: `PATCH /api/bots/:id/profile` for presentation/menu fields only, `POST /api/bots/:id/duplicate`, and `DELETE /api/bots/:id` for the confirmed phone delete. The general bot PATCH (execution policy, workspace, computer, integrations) stays closed.
- **Developer mode** in Android Settings → Preferences (persisted on the phone, searchable in Settings) reveals technical chat details: the current task's input/output/total tokens, turns, cost, Auto route and working folder; the live reasoning/thinking stream while a turn runs; and raw shell/tool commands as monospace chips with running/ok/failed status. The default calm view hides raw tool calls while keeping handoffs and errors visible, matching desktop.
- All new Android copy is localized in English and Bulgarian.

## 2026-12-20 — 0.1.70

- **Android 0.1.31 (versionCode 32)** replaces the long scrolling native screen with four tabs: **Chats**, **Plan**, **Activity**, and **Settings** in the dark KodBot identity with a mint accent.
- **Chats:** the search icon next to notifications opens full-screen search across bots, rooms and transcripts; a result jumps to the exact message with scroll and highlight. The home groups working bots, rooms and teams with filter chips, a needs-you banner and a notifications sheet.
- **Plan:** upcoming schedules grouped by day, a week strip and month calendar, run history, and a bottom-sheet routine editor (once, daily, interval) with run now, pause and delete. The companion and gateway allowlists now permit routines, routine runs, jobs, usage caps and about for paired phones; webhooks, API keys and host settings stay on the computer.
- **Activity:** one timeline for routine runs, webhooks, delegations and live busy turns with attention/running/done filters and a detail sheet (open chat, cancel run, run again). Bottom navigation shows an attention badge.
- **Settings:** searchable grouped home with Connection, Preferences, Notifications, Models & engines, Teams, Knowledge, Voice, Usage & limits, Updates and About subpages. Adds persisted System/Dark/Light themes and read-only usage/cap visibility for the month and a selected bot.
- **Chat polish:** model/status header, task chip, message avatars, day separators and in-chat message search.
- All new Android copy is localized in English and Bulgarian.

## 2026-12-07 — 0.1.69

- **Shopping cards:** when a bot's product list has no image URL, KodBot fetches the merchant listing once and fills the card from its Open Graph / JSON-LD data. Images are cached on the harness and served locally, so most cards render without hotlink failures.
- Click a product image to open it **full screen**. **View details** opens an internal cached reader with title, price, store, description, and image. **Buy now** still opens the merchant in the external browser.
- When a shop page only repeats its own name and a share icon (some Amazon pages), the card uses the page's structured product data instead, and shows no photo rather than a logo.
- Bulgarian and other non-Latin listing titles are kept as titles; only a page whose whole title is the shop's own name is treated as generic.
- **Android 0.1.30:** product cards now show the same cached listing photos, optimized for a phone: a photo opens full screen with pinch-to-zoom, **Details** opens a bottom sheet with the cached title, price, store, description and photo, and a failed preview can be retried without leaving the chat.
- Failed scheduled runs in the **needs you** strip can now be closed with **X**; **Open** clears the whole group of routine reminders instead of leaving the next failure behind. Approvals and questions stay until answered.
- Listing previews are public-http(s)-only and reject loopback, private, link-local, credential-bearing, and oversized URLs before any request. Cached previews are kept for seven days under `~/.kodbot/listings`.

## 2026-11-23 — 0.1.68

- **Bulgarian interface cleanup.** Fixed remaining English copy in Settings → Connections key help, call and group-call statuses, the computer panel, engine settings, search results, team imports, the developer Inspector, group routing hints and room instructions, attachment chips, and routine schedule labels.
- Group hints and room text now translate member names through the same dictionary as the rest of the app, so switching language does not leave a mixed Bulgarian/English sentence.

## 2026-11-23 — 0.1.67

- **KodBot Business — live shared conversations.** The owner can publish a bot as a **live shared conversation**. Every signed-in member sees and can use the same thread from **Settings → Shared bots → Open conversation**; messages are attributed by member and the bot keeps one history. Existing template copies stay independent.
- Live shared bots run on a dedicated shared harness with its own data directory, not in a member's workspace. The organization OpenCode key is passed only to that harness (`OC_ORG_OPENCODE_API_KEY` in the gateway env file); it never reaches a member's tenant. Free OpenCode models work without a key.
- **Usage by member:** the gateway records each shared turn's input/output tokens and estimated USD against the speaker. The owner sees the totals in the shared conversation panel. No payments or invoices are created.
- Member harnesses no longer inherit the gateway's provider API keys.

## 2026-11-23 — 0.1.66

- **Windows Solo first start:** the bundled OpenCode is added to the user PATH, so `opencode` works in a new cmd/PowerShell without a separate install. KodBot's sign-in command also points at the bundled executable, so it no longer depends on npm or PATH.
- Free OpenCode models work without an account, so a fresh install is ready to chat. Signing in is optional and only unlocks paid models; the in-app **Open OpenCode sign-in** button runs the bundled login, and paid-model failures show the sign-in card.
- **Gateway:** a wrong browser password now returns to the login form with a translated error instead of a black JSON screen. Signed-in Business users get **Settings → General → Account → Change password** with current-password verification; all sessions are signed out after a successful change.

## 2026-11-23 — 0.1.65

- App Settings → General → **Language** now has a **New bot names** choice: **Match the app language** (default), **Bulgarian names**, or **English names**. With Bulgarian selected, a new bot gets a Cyrillic Bulgarian name and a Bulgarian greeting; English keeps the original pool. Existing bots are never renamed.
- The choice is per window, like the interface language, and applies to the next bot created with **+ → New Bot**.

## 2026-11-23 — 0.1.64

- **User mode** keeps one calm status line through the whole turn, not only before the first sentence. It names what the bot is doing — thinking, searching, reading, writing, editing, running a command, asking the team, using the computer, or writing a reply — with an animated action icon, a soft sheen, and a timer. When a sentence lands and the bot pauses for its next tool, the line changes to that next action instead of leaving only a blinking caret.
- **Developer mode** still shows the full process: the extended reasoning, expanded by default, and every tool/action chip.
- The queued-message panel stays above the composer in normal flow, collapsed to one line until opened, so it cannot cover the current reasoning or actions.
- Windows installers now list **Kod 13 Ltd** as Publisher (previously a personal name). The Linux deb maintainer uses the same legal name. No `publisherName` is added to the unsigned build, so auto-update keeps working.
- **Windows and Android app icons** now use the same mint K monogram as Linux. Android is **0.1.29** (versionCode 30) so installed phones are offered the update. A real uninstall now resets only the first-run Solo/Business routing, so a fresh install asks again; updates keep the saved choice.

## 2026-11-22 — Calm process view

- The queued-message panel now sits **above the composer in normal flow** instead of floating over the chat. It is collapsed to one line by default and expands on demand, so it no longer hides the current thinking or tool activity. The transcript stays pinned to the latest row when the composer grows.
- **User mode** shows one human progress line — the latest narrated action and a timer — while the bot works. Raw tool chips and the model's extended reasoning are hidden; handoffs, delegation replies, and errors stay visible.
- **Developer mode** shows the full thought process expanded by default, plus every tool action, alongside the transcript.

## 2026-11-22 — 0.1.63

KodBot Solo and KodBot Business, shared bot templates, and OpenCode included.

- First launch asks **KodBot Solo** (local, private, free, no account) or **KodBot Business** (organization server, browser sign-in). Change it later in **Settings → General → Usage mode**.
- Business owners can publish a **shared bot template** from **Settings → Shared bots**: name, title, description, and core `MEMORY.md`, with common secret shapes redacted. Members install their own copy; turns run in their workspace with their own model, key, and quota.
- Packaged builds include **OpenCode 2.3.2** for the platform. The engine is pinned and updated with KodBot releases — it does not self-update. Add an OpenCode API key; new bots prefer the unified OpenCode engine.
- Team leaders now collect delegated replies — including peers outside their own team — in one follow-up turn. Page forms submit again.
- The hosted gateway has a bilingual login and an owner-only **Admin** area for users, invites, temporary passwords, disabling accounts, and session sign-out.
- Android remains **0.1.28** (versionCode 29).

## 2026-11-22 — OpenCode is included

- Packaged KodBot builds now include the official OpenCode CLI for the platform. There is no separate `opencode` install, no PATH setup, and no version to manage. Source checkouts stage it with `pnpm prepare:opencode`.
- The bundled engine is pinned (OpenCode 2.3.2) and updated **with KodBot releases**, never by silent self-update. KodBot still needs an OpenCode API key or other model access.
- Existing bots keep the engine they already use. New bots prefer the unified OpenCode engine when it is available and authenticated. A bot can still point at a different `opencode` binary in Engines.
- The OpenCode MIT notice ships in `LICENSES/OpenCode-MIT.txt` and beside the binary.
- Linux/macOS/Windows packaging stages the matching platform binary. The desktop installer grows accordingly; the Linux server needs the binary staged and `OC_EXTRA_PATH` set.

## 2026-11-22 — Team leaders collect cross-team replies

- Fixed a team leader going quiet after delegating to **bots outside its own team**. The collecting turn now starts for a leader's whole delegation batch, not only when a target is a member of that leader's team. Quill delegating to Watcher and Кари (both in other teams) is the case that exposed it.
- The follow-up still runs once per batch, carries the replies into the leader's context, and cannot delegate again in that turn.

## 2026-11-22 — Shared bot templates

- KodBot Business owners can publish a bot as a **shared bot template**. Only the name, title, description, and core `MEMORY.md` are shared; common secret shapes are redacted before the template leaves the owner's harness.
- Every member can install a shared bot into their own workspace. The copy is independent: turns run there, with that member's model, key, and usage quota. The gateway never executes a bot, so per-speaker billing stays natural.
- The Shared bots section is visible only in Business. It shows the published templates, the owner's publish controls, and the member's install action. Existing installed copies are not updated by later template changes in this version.
- This is the first shared-bot slice; live shared conversations, a single bot instance across accounts, organization-key proxying, and per-speaker billing for a live shared bot are still to come.

## 2026-11-22 — KodBot Solo and KodBot Business

- First launch now asks how you want to use KodBot. **KodBot Solo** runs the server on your computer: local, private, free, no account. **KodBot Business** connects to your organization's KodBot server and signs you in with your browser.
- The choice is reversible: **Settings → General → Usage mode** can switch between this computer and an organization server, and shows which edition the current server puts you in.
- This first slice is the edition choice, the organization connect flow, and the usage-mode card. Shared bots across accounts, per-speaker billing, and an organization key are still to come.

## 2026-11-21 — Team leaders collect delegated work

- A **team leader** that delegates tasks with `delegate_bot` now gets one follow-up turn when the last teammate finishes, carrying their replies, so it can synthesize the result instead of going quiet. The collecting turn cannot delegate again, which keeps the fan-out one hop deep.
- The follow-up waits if the leader is busy and runs when it is free; the full replies still live in each `A ⇄ B` channel.
- Fixed successful delegation jobs showing the error “Delegated turn did not finish” even when they completed.

## 2026-11-21 — Page forms work again

- Fixed **Send answers** (and every other form) on bot pages: the page preview sandbox now permits a form's own submit handler to run, so a question page can hand its answers back to the bot and close itself. A real form navigation is still blocked; the page can only post its text to the KodBot bridge.
- This applies to the chat preview, the full-screen page viewer, and the Pages tab in bot settings.

## 2026-11-21 — Gateway admin

- Settings has an **Admin** area for the gateway owner: list accounts, create and revoke one-time invites, give a member a temporary password, disable or enable an account, and sign out every session.
- The owner account cannot be disabled, and members never see the Admin tab or reach the admin routes.
- Temporary passwords and invite codes are shown once, with a copy button. Creating an invite can pin it to an email address and choose 1, 7, or 30 days.
- A locked-out person sees "Forgot your password? Ask the owner to reset it" on the login page, in English and Bulgarian.
- The Admin screen is translated into Bulgarian together with the rest of Settings.

## 2026-11-21 — Gateway login

- The hosted gateway login and registration page now supports **English and Bulgarian**. The switch is a real link, the choice is remembered in a cookie, and the page follows the browser language.
- Common sign-in and invite errors are translated too.

## 2026-11-20 — 0.1.62

- Hard spending caps: per-bot daily token and USD limits, plus app-wide monthly token and USD limits. Empty/0 means off. A turn that is already running always finishes; the next turn is refused with a clear “cap reached” error.
- Usage is recorded in a local append-only ledger (`usage-ledger.jsonl`), so daily and monthly windows survive restarts. Settings shows today’s bot spend and this month’s total.
- Server runtime moved to Node.js **24.22.3** (security patches through 11 Nov 2026); pnpm **10.34.9**. The harness, companion, and gateway run on the patched runtime.

## 2026-11-20 — 0.1.61

- Android 0.1.28: **Send now** on queued messages, and a full **Knowledge** editor for the global book and each team book (core + topics).
- Native Claude steering is available experimentally with `KODBOT_CLAUDE_STEERING=1`: stdin stays open, a second stream-json message can join the turn, and input closes after two minutes with fallback to the normal queue. Off by default until the CLI’s EOF behavior is verified.
- Shared knowledge editor includes a visible warning that the global book is readable by every bot; keep client-sensitive material in a team book or a topic.

## 2026-11-19 — 0.1.60

- Routine suggestions are now global + per-bot, off by default. Enable them in Settings → General or override them in Bot settings.
- **Send now** on a queued prompt: press Enter on the focused card or click the send button. ACP and Codex engines can join the running turn at a safe point; other engines queue it for the end of the turn. This lets you correct or extend the current task without pressing Stop.
- Fixed the team-shared cloud computer: provision, join, sleep, exec, and screenshot now resolve the same team scope as status and normal turns. Previously those actions still looked at the bot’s private box.

## 2026-11-19 — 0.1.59

- Shared knowledge: a global core for every bot (owner, mission, projects, skills, preferences) plus a separate book for each team. The compact core rides every turn; full topics are snapshotted into each bot’s workspace and read on demand.
- Knowledge editor in Settings, with Global and Team tabs, topics, a template, and secret redaction. Bots propose durable facts in chat; the book button on a bot reply saves a proposal after a person edits and approves it.
- Public dated changelog at `/changelog` (no login), backed by `CHANGELOG.md` in the repo and bundled with the server.
- The last English desktop panels are translated: Engines, Local Computer, the Local VM viewer, the team library, and the Inspector.

## 2026-11-19 — 0.1.58

- Skill routing: Auto classifies each turn as code, screen, translate, or general. Code and screen work stay on a strong model; screen work prefers vision.
- Economy mode: a per-bot toggle that lets short, simple questions use a faster or free model. Off by default on desktop and Android.
- Routine offers: a finished multi-step turn can offer “Save this as a routine?” with an editable prompt and time. Saving keeps it paused.
- Team-shared cloud computer: a bot in a team can share one Box machine, browser logins, and files with its teammates.
- Bulgarian on Android: a full Bulgarian interface and a Language switch in Settings. Android 0.1.27 / versionCode 28.
- Desktop EN/BG now covers the main remaining panels, approval cards, update banner, rooms, calls, engine setup, API keys, and the computer panel.

## 2026-11-19 — 0.1.57

- Warm ACP sessions: ACP engines keep their process for 10 minutes after a successful turn (up to four parked), so the next message continues the same session without reloading it.
- Prompt once: the stable system layer is sent once per prompt-style session; memory, pages, computer notes, tagged teammates, and webhook notes still ride every turn.
- Tool trace: a fresh replay includes a short diary of recently used tools.
- Work alone (off by default, Bot settings): one automatic continuation when a turn stops with an open checklist or a denied tool, then a “This still needs you” card. It never widens approvals.

## 2026-11-19 — 0.1.56

- Settings → About shows the running version and its components: Node, platform and architecture; the desktop shell’s Electron, Chromium and Node; every available engine CLI with its probed version; and the local speech stack.
- A remote desktop and server on different versions are called out.

## 2026-11-15 — 0.1.55

- A server restart or crash mid-turn no longer looks like a silent stop: the next startup appends a visible interruption note and marks the bot unread.

## 2026-11-15 — 0.1.54

- Android page file links download through Android’s DownloadManager, with progress in the notification shade and the file in Downloads.

## 2026-11-15 — 0.1.53

- Task menus on desktop and Android: rename, archive, restore, and delete from the task list.
