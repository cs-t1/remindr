# remindr

A calendar, notes and reminders app for Android 16, loosely inspired by Fantastical, built around energy levels and a daily plan advisor. Its smart parts run through [Hermes](https://hermes-agent.nousresearch.com/) (or any OpenAI-compatible server you point it at): the phone holds no model API keys, and Hermes signs in to whatever models it uses on your Mac.

- **Today** — a bento in remindr's own palette: a gradient hero in the event's colour for what's on now (or next) with the time left and a Join button, coloured tiles with shape badges for energy, sleep and what comes after, then the rest of the day. A floating pill bar switches tabs; Settings can follow your wallpaper colours instead. The morning brief sits under the hero all day, with a button to ask Hermes for a fresh one; tap it to fold it down to its headline. Two panes on wide or square screens; dense layout on small ones.
- **Agenda** — a day timeline by default: your energy curve as a band down the side, events in their calendar colors with Join on Meet calls, and dashed "fits here" chips in free gaps that drop one of your quick schedules into the gap with one tap (and an Undo). Day pills carry three bars for how much energy each day takes (amber from 1.5 h booked, red from 3.5 h, weighted by each event's energy). A 3-day grid and a 60-day list are one tap away; both grids pinch to zoom. Invitations get Going / Maybe / Not going, declined ones fade out, and Google's Meet boilerplate is hidden from event details. The 3-day view scrolls as one continuous strip and settles on a day. Long-press a block to drag it: it sticks to your finger while the others slide out of the way, and a dashed outline shows where it will land; tap the "Tap to overlap" chip with another finger to drop it on top of others instead. In the 3-day view, drag a held block sideways onto another day: the outline shows where it lands there while that day's blocks make room; hold it at the edge of the screen to scroll to more days. Drag the handles on a held block to change its length. Everything moves at once with Undo. A fixed block it already overlapped doesn't stop it, and a spot with no room gets jumped over. Each block is fixed, flexible, free or behind: meetings with other people and read-only calendars are always fixed; repeating events and calls are fixed unless you say otherwise; meals and sleep are flexible inside sensible windows (lunch 11:30–14:30) and shrink before they move; everything else is free; and a block tagged background (out of office, travel days) sits behind the others without blocking them. Pick per event in its details; the choice is saved as a `[flex: …]` line in the event's notes, next to `[energy: …]`, so Hermes and the Mac read it too. Dragging one day of a repeating event moves only that day, on synced calendars. Blocks can form a group, one main block and its secondaries: "Add travel before and after" in an event's details adds travel blocks that stay glued to its start and end, move when it moves, and can't be moved or resized on their own (`[group: id]` on the main block, `[group: id secondary]` on the others). Commute blocks Hermes proposes are grouped with the event they lead to. A group's main block can be Behind (an office day): other blocks sit on top of it, and dragging or resizing it carries its travel along. Sleep that ends the next morning can be dragged too. The magnifier in the header searches your events, and the reload button asks your accounts to sync. Tasks can carry a length (tap a task, pick 15 min to 2 h): Plan in Tasks gives each one the first free slot before its due date, between 9:00 and 20:00, and planning runs again each morning for slots that slipped; a slot you drag stays where you put it, and finishing the task clears its future slots. In Day and 3-day views, hold a task in the tray under the dates and drop it on the grid to timebox it. An event's details can duplicate it at the same time, tomorrow or next week.
- **Plan** — one-tap requests to Hermes instead of a chat. Quick schedules ("Admin block, at least 15 min, low energy") ask for a free slot today, this week or this month; you define them in Settings, with an optional "longer if there's room". Organize today, tomorrow or the week, offload the day, or load it more. Results come back as cards you apply: slot a to-do, move a movable event, add a block, a bedtime, a wake-up alarm. "Something else…" takes free text, which is also how you ask for a new event in your own words. When Hermes needs permission or a clarification mid-run, it shows up as a card you answer. "Sync Hermes tasks" mirrors your Hermes kanban board as to-dos (tag a to-do #hermes to send it the other way).
- **Tasks** — your CalDAV task lists, through the tasks app DAVx⁵ syncs into (OpenTasks or Tasks.org). Three tiles count what's overdue, due today and due this week, and filter the list. Tick a task off, or tap it to schedule it: today, this evening, tomorrow, the weekend, next week, the best slot for your energy, or a date and time you pick. Changes sync back through DAVx⁵.
- **Notes** — standalone or attached to an event or reminder; open them from the note button on Today.
- **Insights** — weekday × hour heatmap (each square is how much of that hour is booked in a typical week), typical day, AI-categorised "how often do I do X", a written analysis, and questions about your schedule.
- **Quick add** — behind the + on Today and Agenda: `Lunch with Sam friday 1pm at Café Flore !low`, `remind me to call mom in 2 hours`, `Gym every tuesday 7pm #health`, `note: trip ideas`. Parsed on-device; ✨ re-parses through Hermes.
- **Focus mode** — one task full screen with a countdown ring and what's next; a Live Update while it runs, and an overrun nudge.
- **Plan vs reality** — focus sessions record how long things really take; slots and spread sessions are padded to match, and Insights shows the ratio.
- **Break it down / spread / sweep** — Hermes splits a to-do into tiny steps (step one gets scheduled); "Spread before the due date" places work sessions in matching-energy slots; stale to-dos get a weekly amnesty sweep.
- **Habits** — "Gym 3× a week": remindr finds the slots each week, one a day at most.
- **Coffee and pills** — ☕ / ⚡ IR / ⏳ XR buttons log to a calendar you choose (same type within 15 minutes groups into one event: "2 XR pills") and shape the day's energy curve.
- **Routines** — step-by-step routines like your morning, with a countdown for each step, a "done around" time, spoken prompts, and a live notification with Done / Skip / +2 min. Tick steps in any order; a nudge comes when a step runs over. Start them from Today, or from the alarm page after "I'm up". Edit them in Settings.
- **Reminders that come back** — a to-do reminder repeats every 5 to 30 minutes until you tap Done or snooze it; swiping it away doesn't stop it. Quiet from 22:00 to 8:00.
- **Wake-up alarms** — events in a calendar named Alarms, or titled "Wake up…" / "⏰…", ring as real alarms over the lock screen. With Hermes connected, remindr asks it for your morning brief a few minutes before the alarm (the weather where you are, anything special in the day, yesterday in the trading world, a few headlines) and shows it on the alarm page; without Hermes, or when it doesn't answer in time, the alarm rings anyway with the on-device brief. "I'm up" silences the alarm and leaves the brief on screen. Each evening remindr sets tomorrow's alarm for you: your first commitment before noon, minus travel and the time you need to get ready, adjusted by Hermes when it's connected. An alarm you set yourself is never moved, and "Set tomorrow's alarm" on Today runs the same check on demand and replaces whatever alarm is there.
- **Notifications** — reminders with Done/Snooze, Android 16 Live Updates for your next event (with a Join button for Meet calls), your commute ("leave in 9 min") and focus, transition nudges ("wrap up X → Y at 13:00 · leave by 12:35"), a 7:30 morning brief with heads-ups (overbooked, no lunch, back-to-back), energy check-ins.
- **Capture anywhere** — Quick Settings tiles (Quick add, Log energy), app shortcuts, voice input, the share sheet.
- **Widgets** — a Glance agenda widget (next up in small sizes, list and week strip in larger ones) with generated previews: tap a day or the ‹ › arrows to look ahead, tap the date to come back. And a quick schedule widget: one pill per quick schedule, which opens Plan and asks Hermes for a slot today. Add both from Settings.

Each block alerts at most once — the transition nudge, plus "leave now" when there's travel. The Live Updates stay silent and only refresh while the phone is awake, and calendar changes are picked up by a system job rather than a running listener, so remindr doesn't wake the phone between alerts.

Events live in the Android Calendar Provider, so Google accounts and CalDAV (via DAVx⁵) sync them everywhere. Energy tags travel with each event as an `[energy: high]` line at the top of its description, so every synced client sees them.

## Build

Everything comes from the flake; nothing is installed globally.

```bash
nix develop
./gradlew :core:test :app:assembleDebug
remindr-emulator          # creates and boots an Android 16 AVD
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Hermes

remindr talks to the Hermes gateway's OpenAI-compatible API server (`/v1/responses` with a named `conversation`, so the planning thread persists and shares Hermes' memory with your other channels such as Signal).

1. Enable the API server in Hermes and set `API_SERVER_KEY`.
2. Make it reachable from the phone — it binds to `127.0.0.1:8642` by default. Over Tailscale: `tailscale serve --bg 8642`, then use `https://<machine>.<tailnet>.ts.net/v1`; or set `API_SERVER_HOST=0.0.0.0` on a trusted network.
3. In remindr → Settings → Assistant, pick **Hermes**, paste the URL and the key.

Each message to Hermes starts with a `[remindr context]` block (events with ids and a movable flag, open to-dos, energy curve, sleep, commute). Hermes answers in prose and may end with a fenced `remindr-plan` JSON block, which the app shows as applicable cards. Hermes never writes to your calendars itself: the phone and the Mac app apply the cards you accept.

## Mac app

`mac/` is a native SwiftUI app (macOS 14 or later, Apple silicon), about 1 MB to download.

- **Today** — what's on now or next with the time left and Join for Meet calls, heads-ups, today with the free time between events and "fits here" chips for your quick schedules, what's due, tomorrow and the rest of the week.
- **Calendar** — a sidebar with the month at a glance (a dot per calendar colour under each day; click a day to jump there) and the next seven days listed underneath, a Day / Week / Month / List switcher, and a search box. Events use their own colour when the calendar gives them one, and their calendar's colour otherwise. Swipe sideways on the trackpad to scroll through days, or through months in the Month view. A card in the corner counts down to the end of the current block or the start of the next one. Drag a block in the day or week grid to move it, onto another day too, or drag its top or bottom edge to change its length; whatever is in the way slides aside by the same rules as the phone (fixed, flexible, free, behind, and groups), declined invitations never block, a block that can't stay anywhere along the way gets jumped over, a red note says what won't budge, and every change comes with Undo. Hold ⌥ while dragging to drop a block on top of others without moving anything. A group's main block can be set to Behind (where you'll be for the day, say an office day with travel either side): other blocks sit on top of it, dragging it carries its travel along, and the travel blocks still push other blocks aside. A block that starts today and ends tomorrow morning, like sleep, moves too, as long as it doesn't run into the next morning's events. An event's details pick how it behaves when dragged and add or remove travel before and after. Events of a day or more sit behind the grid instead of crowding it. Give tasks a length from the Tasks screen or the sidebar's Tasks list, then Plan my tasks: each gets the first free slot before its due date (9:00–20:00), late ones are flagged, and planning runs again each morning; drag a slot to keep it, and finishing a task clears its future slots. Drag a task from the sidebar onto a day to timebox it. Right-click an event, or use its details, to duplicate it at the same time, tomorrow or next week, or ⌘-drag it to drop a copy.
- **Tasks** — on a wide window, the groups (Overdue, Today, Tomorrow…) sit side by side in columns instead of one long list.
- **Tasks** — your reminder lists: tick a task off, or schedule it from a menu (today, this evening, tomorrow, the weekend, next week, a date and time).
- **Plan** — the same pills as the phone: quick schedules for today, tomorrow, this week or this month, organize, offload, load more, and free text. Results come back as cards you apply. Quick schedules are edited in Settings.
- **Floating timer** (⌘T) — a small always-on-top panel with the current block's countdown, what's next, Join, and 15/25/50-minute focus timers.
- **Menu bar** — the current or next event, today's remaining events, and the timer toggle. Heads-ups arrive as notifications a few minutes before each event, even when the window is closed.

It reads calendars and reminders through macOS, so it sees whatever accounts you added under System Settings › Internet Accounts. For Nextcloud, add a CalDAV account there with Calendars and Reminders turned on; no password is stored in remindr. Invitations show your reply and open in Calendar to change it, because macOS doesn't let other apps answer them. The Hermes URL and conversation live in Settings, and the key in your keychain.

```bash
cd mac
./test.sh          # unit tests (Command Line Tools are enough, no Xcode)
./build.sh         # .build/dist/remindr.app and a DMG
```

The build is ad-hoc signed, not notarized: the first time, macOS blocks it and you allow it under System Settings › Privacy & Security › Open Anyway.

Shortcuts: ⌘1–⌘4 switch panes, ⌘N quick add, ⌘T floating timer, ⌘R refresh, ⌘, Settings.

The older Compose Multiplatform app in `desktop/` (its own CalDAV client, macOS and Linux) is no longer developed; its last build is the `desktop-v1.0.3` release.

## Layout

- `core/` — plain Kotlin/JVM: quick-add parser, energy and intake model, insights, day checks, transition planner, session spreading, plan vs reality, wake rules, plan context, gap suggestions, day load.
- `hermes/` — plain Kotlin/JVM Hermes client (responses, runs with approvals, OpenAI-compatible structured calls) on OkHttp and Jackson.
- `mac/` — the SwiftUI Mac app; `RemindrCore` is the Swift port of the parser, plan and day logic, with the same tests.
- `desktop/` — the retired Compose Multiplatform desktop app and its CalDAV client.
- `app/` — the Android app (Compose, Material 3 Expressive, Room, Glance, Health Connect).
- `flake.nix` — JDK 17, Android SDK and the emulator.
