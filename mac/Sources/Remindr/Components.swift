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
