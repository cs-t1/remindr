import SwiftUI

struct AgendaView: View {
    @Environment(Store.self) private var store
    @State private var week = false
    @State private var anchor = Calendar.current.startOfDay(for: Date())
    @AppStorage("hourHeight") private var hourHeight = 52.0

    var body: some View {
        let cal = Calendar.current
        VStack(spacing: 0) {
            HStack {
                Text(title()).font(.title2.weight(.semibold))
                Spacer()
                Button { shift(-1) } label: { Image(systemName: "chevron.left") }
                Button("Today") { anchor = cal.startOfDay(for: Date()) }
                Button { shift(1) } label: { Image(systemName: "chevron.right") }
                Picker("", selection: $week) {
                    Text("List").tag(false)
                    Text("Week").tag(true)
                }
                .pickerStyle(.segmented)
                .frame(width: 140)
            }
            .padding(.horizontal, 24)
            .padding(.vertical, 12)
            if week {
                WeekGrid(start: weekStart(), hourHeight: $hourHeight)
            } else {
                AgendaList(from: anchor)
            }
        }
        .navigationTitle("Agenda")
    }

    private func weekStart() -> Date {
        let cal = Calendar.current
        return cal.dateInterval(of: .weekOfYear, for: anchor)?.start ?? anchor
    }

    private func shift(_ n: Int) {
        anchor = Calendar.current.date(byAdding: .day, value: n * (week ? 7 : 30), to: anchor)!
    }

    private func title() -> String {
        let cal = Calendar.current
        let start = week ? weekStart() : anchor
        let end = cal.date(byAdding: .day, value: week ? 6 : 29, to: start)!
        if cal.isDate(start, equalTo: end, toGranularity: .month) { return Fmt.month.string(from: start) }
        return "\(start.formatted(.dateTime.month(.abbreviated))) – \(Fmt.month.string(from: end))"
    }
}

private struct AgendaList: View {
    @Environment(Store.self) private var store
    let from: Date

    var body: some View {
        let cal = Calendar.current
        let days = (0..<30).map { cal.date(byAdding: .day, value: $0, to: from)! }
        let events = store.visible
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 6) {
                ForEach(days, id: \.self) { day in
                    let items = events.filter { $0.occurs(on: day) }
                    if !items.isEmpty || cal.isDateInToday(day) {
                        HStack(alignment: .firstTextBaseline) {
                            SectionHeader(title: Fmt.dayTitle(day), detail: cal.isDateInToday(day) || cal.isDateInTomorrow(day) ? Fmt.day.string(from: day) : nil)
                            if !items.isEmpty { LoadDot(load: store.load(on: day)) }
                        }
                        if items.isEmpty { Text("Nothing planned").foregroundStyle(.secondary) }
                        DayList(events: items, now: store.now, suggestions: store.suggestions(on: day))
                    }
                }
            }
            .padding(.horizontal, 24)
            .padding(.bottom, 24)
            .frame(maxWidth: 760, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
    }
}

private struct WeekGrid: View {
    @Environment(Store.self) private var store
    let start: Date
    @Binding var hourHeight: Double
    @State private var pinchBase: Double?

    var body: some View {
        let cal = Calendar.current
        let days = (0..<7).map { cal.date(byAdding: .day, value: $0, to: start)! }
        let events = store.visible
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                Color.clear.frame(width: 48)
                ForEach(days, id: \.self) { d in
                    VStack(spacing: 2) {
                        Text(d.formatted(.dateTime.weekday(.abbreviated))).font(.caption).foregroundStyle(.secondary)
                        Text("\(cal.component(.day, from: d))")
                            .font(.title3.weight(cal.isDateInToday(d) ? .bold : .regular))
                            .foregroundStyle(cal.isDateInToday(d) ? Color.accentColor : .primary)
                        VStack(spacing: 2) {
                            ForEach(events.filter { $0.allDay && $0.occurs(on: d) }) { e in
                                Text(e.title).font(.caption2).lineLimit(1).padding(.horizontal, 4).frame(maxWidth: .infinity, alignment: .leading)
                                    .background(e.color.opacity(0.25), in: RoundedRectangle(cornerRadius: 4))
                            }
                        }
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.horizontal, 12)
            .padding(.bottom, 6)
            Divider()
            ScrollViewReader { proxy in
                ScrollView {
                    ZStack(alignment: .topLeading) {
                        VStack(spacing: 0) {
                            ForEach(0..<24, id: \.self) { h in
                                HStack(alignment: .top, spacing: 0) {
                                    Text(h == 0 ? "" : String(format: "%02d:00", h)).font(.caption2).foregroundStyle(.secondary).frame(width: 44, alignment: .trailing).offset(y: -6)
                                    Rectangle().fill(.quaternary).frame(height: 1).padding(.leading, 4)
                                }
                                .frame(height: hourHeight, alignment: .top)
                                .id(h)
                            }
                        }
                        HStack(alignment: .top, spacing: 0) {
                            Color.clear.frame(width: 48)
                            ForEach(days, id: \.self) { d in
                                DayColumn(day: d, events: events.filter { !$0.allDay && $0.occurs(on: d) }, hourHeight: hourHeight, now: store.now)
                                    .frame(maxWidth: .infinity)
                            }
                        }
                    }
                    .padding(.horizontal, 12)
                    .frame(height: hourHeight * 24)
                }
                .onAppear { proxy.scrollTo(7, anchor: .top) }
            }
            .gesture(
                MagnifyGesture()
                    .onChanged { v in
                        let base = pinchBase ?? hourHeight
                        pinchBase = base
                        hourHeight = min(160, max(28, base * v.magnification))
                    }
                    .onEnded { _ in pinchBase = nil }
            )
        }
    }
}

private struct DayColumn: View {
    let day: Date
    let events: [Event]
    let hourHeight: Double
    let now: Date

    var body: some View {
        let cal = Calendar.current
        let dayStart = cal.startOfDay(for: day)
        let lanes = Self.lanes(events)
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                ForEach(events) { e in
                    let (lane, count) = lanes[e.id] ?? (0, 1)
                    let top = max(0, e.start.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    let bottom = min(24 * 3600, e.end.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    let width = geo.size.width / CGFloat(count)
                    WeekEvent(event: e, compact: bottom - top < 36)
                        .frame(width: max(0, width - 3), height: max(22, bottom - top - 2))
                        .offset(x: CGFloat(lane) * width + 1, y: top + 1)
                }
                if cal.isDateInToday(day) {
                    let y = now.timeIntervalSince(dayStart) / 3600 * hourHeight
                    Rectangle().fill(.red).frame(height: 2).offset(y: y)
                }
            }
        }
    }

    private static func lanes(_ events: [Event]) -> [String: (Int, Int)] {
        var out: [String: (Int, Int)] = [:]
        var group: [(Event, Int)] = []
        var groupEnd = Date.distantPast
        func flush() {
            let count = (group.map(\.1).max() ?? 0) + 1
            for (e, lane) in group { out[e.id] = (lane, count) }
            group = []
        }
        for e in events.sorted(by: { $0.start < $1.start }) {
            if e.start >= groupEnd { flush() }
            var lane = 0
            while group.contains(where: { $0.1 == lane && $0.0.end > e.start }) { lane += 1 }
            group.append((e, lane))
            groupEnd = max(groupEnd, e.end)
        }
        flush()
        return out
    }
}

private struct WeekEvent: View {
    let event: Event
    let compact: Bool
    @State private var detail = false

    var body: some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(event.title).font(compact ? .caption2.weight(.semibold) : .caption.weight(.semibold)).lineLimit(compact ? 1 : 2).strikethrough(event.declined)
            if !compact { Text(Fmt.time.string(from: event.start)).font(.caption2).foregroundStyle(.secondary) }
        }
        .padding(.horizontal, 5)
        .padding(.vertical, compact ? 1 : 4)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(event.color.opacity(event.declined ? 0.1 : 0.25), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
        .overlay(alignment: .leading) { Rectangle().fill(event.color).frame(width: 3).clipShape(RoundedRectangle(cornerRadius: 2)) }
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
    }
}
