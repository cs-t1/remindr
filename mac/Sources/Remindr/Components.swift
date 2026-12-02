import AppKit
import RemindrCore
import SwiftUI

struct EventRow: View {
    let event: Event
    var showDay = false
    var now = Date()
    @State private var detail = false

    var body: some View {
        let past = !event.allDay && event.end <= now
        HStack(spacing: 12) {
            RoundedRectangle(cornerRadius: 2).fill(event.color).frame(width: 4)
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(event.title).font(.headline).strikethrough(event.declined).lineLimit(1)
                    if let e = event.energy { Text(e.emoji).font(.caption) }
                    if event.reply == .pending { Tag(text: "Invitation") }
                }
                Text([showDay ? Fmt.day.string(from: event.start) : nil, event.timeLabel(), event.location].compactMap { $0 }.joined(separator: " · "))
                    .font(.subheadline)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 8)
            if let meet = event.meet, !past, !event.declined {
                JoinButton(url: meet)
            }
            Text(event.calendarTitle).font(.caption).foregroundStyle(.tertiary).lineLimit(1)
        }
        .padding(.vertical, 8)
        .padding(.horizontal, 12)
        .frame(minHeight: 44)
        .background(event.color.opacity(past || event.declined ? 0.06 : 0.14), in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .opacity(past || event.declined ? 0.6 : 1)
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
    }
}

struct Tag: View {
    let text: String

    var body: some View {
        Text(text).font(.caption2.weight(.medium)).padding(.horizontal, 6).padding(.vertical, 2).background(.quaternary, in: Capsule())
    }
}

struct JoinButton: View {
    let url: URL
    var prominent = false

    var body: some View {
        if prominent {
            Button { NSWorkspace.shared.open(url) } label: { Label("Join Meet", systemImage: "video.fill") }
                .buttonStyle(.borderedProminent)
        } else {
            Button { NSWorkspace.shared.open(url) } label: { Label("Join", systemImage: "video.fill") }
                .buttonStyle(.bordered)
                .controlSize(.small)
        }
    }
}

struct GapRow: View {
    let minutes: Int

    var body: some View {
        HStack {
            Rectangle().fill(.quaternary).frame(height: 1)
            Text("\(Fmt.duration(TimeInterval(minutes * 60))) free").font(.caption).foregroundStyle(.secondary)
            Rectangle().fill(.quaternary).frame(height: 1)
        }
        .padding(.horizontal, 12)
    }
}

struct EventDetail: View {
    @Environment(Store.self) private var store
    let event: Event
    let dismiss: () -> Void
    @State private var confirm = false

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Circle().fill(event.color).frame(width: 10, height: 10)
                Text(event.title).font(.title3.weight(.semibold))
            }
            Text("\(Fmt.dayTitle(event.start)) · \(event.timeLabel())").foregroundStyle(.secondary)
            Label(event.calendarTitle + (event.recurring ? " · repeats" : ""), systemImage: "calendar").foregroundStyle(.secondary)
            if let loc = event.location { Label(loc, systemImage: "mappin.and.ellipse") }
            if let e = event.energy { Text("\(e.emoji) \(e.label) energy") }
            if let notes = event.notes { Text(notes).font(.callout).foregroundStyle(.secondary).lineLimit(8).textSelection(.enabled) }
            if let meet = event.meet { JoinButton(url: meet, prominent: true) }
            if !event.allDay { DragRules(event: store.events.first { $0.id == event.id } ?? event) }
            if let reply = event.reply {
                GroupBox {
                    HStack {
                        Text("Your reply: \(reply.label)")
                        Spacer()
                        Button("Reply in Calendar") { store.openInCalendar(event) }
                    }
                }
            }
            Divider()
            HStack {
                Button("Open in Calendar") { store.openInCalendar(event) }
                Menu("Duplicate") {
                    let cal = Calendar.current
                    Button("Same time") { store.duplicate(event, to: event.start); dismiss() }
                    Button("Tomorrow") { store.duplicate(event, to: cal.date(byAdding: .day, value: 1, to: event.start)!); dismiss() }
                    Button("Next week") { store.duplicate(event, to: cal.date(byAdding: .day, value: 7, to: event.start)!); dismiss() }
                }
                .fixedSize()
                Spacer()
                if event.writable {
                    Button(role: .destructive) { confirm = true } label: { Text(event.recurring ? "Delete…" : "Delete") }
                }
            }
        }
        .padding(16)
        .frame(width: 340)
        .confirmationDialog("Delete \(event.title)?", isPresented: $confirm) {
            Button(event.recurring ? "Delete this one" : "Delete", role: .destructive) { store.delete(event); dismiss() }
            if event.recurring { Button("Delete this and future ones", role: .destructive) { store.delete(event, future: true); dismiss() } }
        }
    }
}

private struct DragRules: View {
    @Environment(Store.self) private var store
    let event: Event

    var body: some View {
        let rule = store.rule(event)
        let choice = Binding<String>(
            get: { FlexMarker.read(event.rawNotes)?.rawValue ?? "auto" },
            set: { store.setFlex(event, Flex(rawValue: $0)) }
        )
        let legs = store.travel(of: event)
        VStack(alignment: .leading, spacing: 6) {
            Text("When you drag things around").font(.caption.weight(.semibold)).foregroundStyle(.secondary)
            if rule.flex != .attached {
                Picker("", selection: choice) {
                    Text("Auto").tag("auto")
                    Text("Fixed").tag(Flex.fixed.rawValue)
                    Text("Flex").tag(Flex.flexible.rawValue)
                    Text("Free").tag(Flex.free.rawValue)
                    Text("Behind").tag(Flex.background.rawValue)
                }
                .pickerStyle(.segmented)
                .labelsHidden()
                .disabled(rule.locked || !event.writable)
            }
            Text(FlexRules.describe(rule)).font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
            if event.writable && event.group?.secondary != true && !event.background {
                if legs.isEmpty {
                    Menu {
                        ForEach([15, 30, 45, 60], id: \.self) { m in
                            Button("\(m) min each way") { store.addTravel(event, minutes: m) }
                        }
                    } label: {
                        Label("Add travel before and after", systemImage: "figure.walk")
                    }
                    .menuStyle(.borderlessButton)
                    .fixedSize()
                } else {
                    Button { store.removeTravel(event) } label: { Label("Remove travel", systemImage: "xmark.circle") }
                        .buttonStyle(.borderless)
                }
            }
        }
    }
}

struct QuickAddPopover: View {
    @Environment(Store.self) private var store
    let done: () -> Void
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            TextField("Lunch with Sam fri 1pm at Café Flore #work", text: $text)
                .textFieldStyle(.roundedBorder)
                .focused($focused)
                .onSubmit {
                    if store.add(text) {
                        text = ""
                        done()
                    }
                }
            if let p = store.parse(text) {
                ParsePreview(entry: p, calendar: p.kind == .event && p.start != nil ? store.calendarFor(tags: p.tags)?.title : store.defaultList()?.title)
            } else {
                Text("Type an event, a to-do (\"remind me to…\") or \"note: …\". Press Return to add.")
                    .font(.caption).foregroundStyle(.secondary)
            }
        }
        .padding(14)
        .frame(width: 420)
        .onAppear { focused = true }
    }
}

struct ParsePreview: View {
    let entry: ParsedEntry
    let calendar: String?

    var body: some View {
        let kind = entry.kind == .event && entry.start != nil ? "Event" : "To-do"
        let when: String? = entry.start.map { s in
            if entry.allDay { return Fmt.dayTitle(s) }
            return "\(Fmt.dayTitle(s)) \(Fmt.time.string(from: s))" + (entry.end.map { "–\(Fmt.time.string(from: $0))" } ?? "")
        }
        HStack(spacing: 6) {
            Tag(text: kind)
            Text([entry.title, when, entry.location.map { "📍 \($0)" }, entry.energy.map { "\($0.emoji)" }, entry.repeatRule == .none ? nil : entry.repeatRule.label]
                .compactMap { $0 }.joined(separator: " · "))
                .font(.callout)
                .lineLimit(2)
            Spacer()
            if let calendar { Text("→ \(calendar)").font(.caption).foregroundStyle(.secondary) }
        }
    }
}

struct SectionHeader: View {
    let title: String
    var detail: String?

    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(title).font(.headline)
            if let detail { Text(detail).font(.subheadline).foregroundStyle(.secondary) }
            Spacer()
        }
        .padding(.top, 14)
        .padding(.bottom, 2)
    }
}

struct Card<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) { content }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.background.secondary, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
    }
}

enum PillTint: CaseIterable {
    case peach, mint, lavender, sky, butter, rose

    private var hex: (UInt32, UInt32, UInt32, UInt32) {
        switch self {
        case .peach: (0xFFE3D3, 0x6B3A1F, 0x4A2E22, 0xFFD9C4)
        case .mint: (0xD5F5E3, 0x1F5A3A, 0x1F3A2C, 0xC4F0D8)
        case .lavender: (0xE9E5FF, 0x3A2F8A, 0x2E2A55, 0xDCD6FF)
        case .sky: (0xDCEEFF, 0x1F4A7A, 0x1E3550, 0xCFE4FF)
        case .butter: (0xFFF0C2, 0x6B4D00, 0x4A3A10, 0xFFE08A)
        case .rose: (0xFFDDE8, 0x7A1F45, 0x4F2233, 0xFFD0E0)
        }
    }

    private static func dynamic(_ light: UInt32, _ dark: UInt32) -> Color {
        func ns(_ v: UInt32) -> NSColor {
            NSColor(srgbRed: CGFloat((v >> 16) & 0xFF) / 255, green: CGFloat((v >> 8) & 0xFF) / 255, blue: CGFloat(v & 0xFF) / 255, alpha: 1)
        }
        return Color(nsColor: NSColor(name: nil) { $0.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua ? ns(dark) : ns(light) })
    }

    var container: Color { Self.dynamic(hex.0, hex.2) }
    var content: Color { Self.dynamic(hex.1, hex.3) }
}

func emojiFor(_ name: String) -> String {
    let n = name.lowercased()
    func any(_ words: [String]) -> Bool { words.contains { n.contains($0) } }
    if any(["admin", "email", "mail", "inbox", "paper"]) { return "🗂️" }
    if any(["sport", "gym", "run", "climb", "swim", "yoga", "bike", "workout"]) { return "🏃" }
    if any(["deep", "focus", "write", "code"]) { return "🎧" }
    if any(["walk", "outside", "fresh air"]) { return "🚶" }
    if any(["read", "book", "study", "learn"]) { return "📖" }
    if any(["call", "phone"]) { return "📞" }
    if any(["clean", "chore", "house", "laundry"]) { return "🧺" }
    if any(["cook", "meal", "lunch", "dinner"]) { return "🍳" }
    if any(["break", "rest", "nap", "meditat"]) { return "🌿" }
    return "✨"
}

struct FitChip: View {
    @Environment(Store.self) private var store
    let suggestion: GapSuggestion

    var body: some View {
        Button { store.fit(suggestion) } label: {
            HStack(spacing: 6) {
                Image(systemName: "plus")
                Text("\(emojiFor(suggestion.slot.name)) \(suggestion.slot.name) fits here")
                Text("· \(Fmt.time.string(from: suggestion.start)) · \(Fmt.duration(TimeInterval(suggestion.minutes * 60)))").foregroundStyle(.secondary)
                Spacer()
            }
            .font(.callout)
            .padding(.vertical, 8)
            .padding(.horizontal, 12)
            .frame(maxWidth: .infinity)
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(.secondary.opacity(0.6), style: StrokeStyle(lineWidth: 1, dash: [5, 4])))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .help("Add \(suggestion.slot.name) to your calendar here")
    }
}

struct LoadDot: View {
    let load: Load

    var body: some View {
        let color: Color = load == .heavy ? .red : load == .moderate ? .orange : load == .light ? .green : .secondary
        HStack(spacing: 4) {
            Circle().fill(color).frame(width: 7, height: 7)
            Text("\(load.label) day")
        }
        .font(.subheadline)
        .foregroundStyle(.secondary)
    }
}
