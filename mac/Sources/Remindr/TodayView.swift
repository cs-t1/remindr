import RemindrCore
import SwiftUI

struct TodayView: View {
    @Environment(Store.self) private var store

    var body: some View {
        let cal = Calendar.current
        let now = store.now
        let today = cal.startOfDay(for: now)
        let events = store.visible
        let todays = events.filter { $0.occurs(on: today) }
        let tomorrow = cal.date(byAdding: .day, value: 1, to: today)!
        let week = (2..<7).map { cal.date(byAdding: .day, value: $0, to: today)! }
        let dueTasks = store.tasks.filter { $0.due.map { $0 < tomorrow } ?? false }.sorted { ($0.due ?? .distantFuture) < ($1.due ?? .distantFuture) }
        let warnings = DayChecks.overload(day: today, blocks: todays.filter { !$0.allDay && !$0.declined }.map { Block(title: $0.title, start: $0.start, end: $0.end, energy: $0.energy) })

        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                Header(now: now)
                AccessBanner()
                NowCard(now: now)
                if !warnings.isEmpty {
                    Card {
                        Label("Heads-up", systemImage: "exclamationmark.triangle").font(.headline).foregroundStyle(.orange)
                        ForEach(warnings, id: \.self) { Text("• \($0)").font(.callout) }
                    }
                }
                HStack(alignment: .firstTextBaseline) {
                    SectionHeader(title: "Today", detail: todays.isEmpty ? "Nothing planned" : "\(todays.count) event\(todays.count == 1 ? "" : "s")")
                    LoadDot(load: store.load(on: today))
                }
                DayList(events: todays, now: now, suggestions: store.suggestions(on: today))
                if !dueTasks.isEmpty {
                    SectionHeader(title: "Due today", detail: "\(dueTasks.count)")
                    ForEach(dueTasks) { TaskRow(task: $0, overdue: ($0.due ?? now) < today) }
                }
                let tomorrows = events.filter { $0.occurs(on: tomorrow) }
                SectionHeader(title: "Tomorrow", detail: Fmt.day.string(from: tomorrow))
                if tomorrows.isEmpty { Text("Nothing planned").foregroundStyle(.secondary) }
                DayList(events: tomorrows, now: now, suggestions: store.suggestions(on: tomorrow))
                let later = week.flatMap { d in events.filter { $0.occurs(on: d) && cal.isDate($0.start, inSameDayAs: d) } }
                if !later.isEmpty {
                    SectionHeader(title: "Rest of the week")
                    ForEach(later) { EventRow(event: $0, showDay: true, now: now) }
                }
            }
            .padding(24)
            .frame(maxWidth: 760, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .navigationTitle("Today")
    }
}

private struct Header: View {
    let now: Date

    var body: some View {
        let cal = Calendar.current
        HStack(alignment: .firstTextBaseline, spacing: 10) {
            Text("\(cal.component(.day, from: now))").font(.system(size: 44, weight: .semibold, design: .rounded)).foregroundStyle(Color.accentColor)
            VStack(alignment: .leading) {
                Text(now.formatted(.dateTime.weekday(.wide))).font(.title3.weight(.medium))
                Text(now.formatted(.dateTime.month(.wide).year())).foregroundStyle(.secondary)
            }
        }
    }
}

struct AccessBanner: View {
    @Environment(Store.self) private var store

    var body: some View {
        if store.calendarAccess == .denied {
            Card {
                Text("remindr can't see your calendars").font(.headline)
                Text("Allow it in System Settings › Privacy & Security › Calendars, then add your Nextcloud under Internet Accounts if it isn't there yet.").font(.callout)
                HStack {
                    Button("Open Privacy Settings") { NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Calendars")!) }
                    Button("Internet Accounts") { NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.Internet-Accounts-Settings.extension")!) }
                }
            }
        }
    }
}

private struct NowCard: View {
    @Environment(Store.self) private var store
    let now: Date

    var body: some View {
        let events = store.visible
        if let current = Blocks.current(events, at: now) {
            let next = Blocks.next(events, after: now)
            Card {
                Text("Now").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
                HStack(alignment: .firstTextBaseline) {
                    Text(current.title).font(.title2.weight(.semibold))
                    Spacer()
                    Text("\(Fmt.duration(current.end.timeIntervalSince(now))) left").font(.title3).monospacedDigit()
                }
                ProgressView(value: min(1, max(0, now.timeIntervalSince(current.start) / current.end.timeIntervalSince(current.start))))
                    .tint(current.color)
                HStack {
                    Text(current.timeLabel() + (current.location.map { " · \($0)" } ?? "")).foregroundStyle(.secondary)
                    Spacer()
                    if let meet = current.meet { JoinButton(url: meet, prominent: true) }
                }
                if let next { Text("Then \(next.title) at \(Fmt.time.string(from: next.start))").font(.callout).foregroundStyle(.secondary) }
            }
        } else if let next = Blocks.next(events, after: now) {
            Card {
                Text("Free for \(Fmt.duration(next.start.timeIntervalSince(now)))").font(.title2.weight(.semibold))
                HStack {
                    Text("Next: \(next.title) at \(Fmt.time.string(from: next.start))").foregroundStyle(.secondary)
                    Spacer()
                    if let meet = next.meet, next.start.timeIntervalSince(now) < 15 * 60 { JoinButton(url: meet, prominent: true) }
                }
            }
        } else {
            Card {
                Text("Nothing else today").font(.title2.weight(.semibold))
                Text("Enjoy the open time.").foregroundStyle(.secondary)
            }
        }
    }
}

struct DayList: View {
    let events: [Event]
    let now: Date
    var suggestions: [GapSuggestion] = []

    private enum Entry: Identifiable {
        case event(Event)
        case fit(GapSuggestion)

        var id: String {
            switch self {
            case .event(let e): "e" + e.id
            case .fit(let g): "g" + g.id
            }
        }

        var start: Date {
            switch self {
            case .event(let e): e.start
            case .fit(let g): g.start
            }
        }
    }

    var body: some View {
        let allDay = events.filter(\.allDay)
        let timed = events.filter { !$0.allDay }
        let entries = (timed.map(Entry.event) + suggestions.map(Entry.fit)).sorted { $0.start < $1.start }
        VStack(alignment: .leading, spacing: 6) {
            ForEach(allDay) { EventRow(event: $0, now: now) }
            ForEach(Array(entries.enumerated()), id: \.element.id) { i, entry in
                switch entry {
                case .fit(let g):
                    FitChip(suggestion: g)
                case .event(let e):
                    if i > 0, !e.declined, case .event = entries[i - 1] {
                        let lastEnd = timed.filter { !$0.declined && $0.start < e.start }.map(\.end).max()
                        if let lastEnd, e.start.timeIntervalSince(lastEnd) >= 20 * 60 {
                            GapRow(minutes: Int(e.start.timeIntervalSince(lastEnd) / 60))
                        }
                    }
                    EventRow(event: e, now: now)
                }
            }
        }
    }
}
