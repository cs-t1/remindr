import SwiftUI

struct AgendaView: View {
    @Environment(Store.self) private var store
    @State private var week: Bool

    init(week: Bool = false) {
        _week = State(initialValue: week)
    }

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
    private let gutter: CGFloat = 52

    var body: some View {
        let cal = Calendar.current
        let days = (0..<7).map { cal.date(byAdding: .day, value: $0, to: start)! }
        let events = store.visible
        let nowHour = cal.component(.hour, from: store.now)
        VStack(spacing: 0) {
            HStack(alignment: .top, spacing: 0) {
                Spacer().frame(width: gutter, height: 1)
                ForEach(days, id: \.self) { d in
                    let today = cal.isDateInToday(d)
                    let allDay = events.filter { $0.occurs(on: d) && ($0.allDay || $0.covers(d)) }
                    VStack(spacing: 4) {
                        HStack(spacing: 6) {
                            Text(d.formatted(.dateTime.weekday(.abbreviated))).font(.subheadline).foregroundStyle(today ? Color.accentColor : .secondary)
                            Text("\(cal.component(.day, from: d))")
                                .font(.subheadline.weight(.semibold))
                                .foregroundStyle(today ? Color.white : .primary)
                                .frame(minWidth: 24, minHeight: 24)
                                .background(today ? Color.accentColor : .clear, in: Circle())
                        }
                        ForEach(allDay.prefix(2)) { e in
                            Text(e.title)
                                .font(.caption2.weight(.medium))
                                .lineLimit(1)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .background(e.color.opacity(0.3), in: RoundedRectangle(cornerRadius: 5, style: .continuous))
                        }
                        if allDay.count > 2 {
                            Text("+\(allDay.count - 2) more").font(.caption2).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 6)
                        }
                    }
                    .padding(.horizontal, 2)
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.horizontal, 12)
            .padding(.bottom, 8)
            .fixedSize(horizontal: false, vertical: true)
            Divider()
            ScrollViewReader { proxy in
                ScrollView {
                    ZStack(alignment: .topLeading) {
                        VStack(spacing: 0) {
                            ForEach(0..<24, id: \.self) { h in
                                HStack(alignment: .top, spacing: 0) {
                                    Text(h == 0 ? "" : String(format: "%02d:00", h))
                                        .font(.caption2)
                                        .monospacedDigit()
                                        .foregroundStyle(.secondary)
                                        .frame(width: gutter - 8, alignment: .trailing)
                                        .offset(y: -6)
                                    Rectangle().fill(.quaternary.opacity(0.6)).frame(height: 1).padding(.leading, 8)
                                }
                                .frame(height: hourHeight, alignment: .top)
                                .id(h)
                            }
                        }
                        HStack(alignment: .top, spacing: 0) {
                            Spacer().frame(width: gutter, height: 1)
                            ForEach(days, id: \.self) { d in
                                DayColumn(day: d, events: events.filter { !$0.allDay && $0.occurs(on: d) && !$0.covers(d) }, hourHeight: hourHeight, now: store.now)
                                    .frame(maxWidth: .infinity)
                                    .frame(height: hourHeight * 24)
                                    .background(cal.isDateInToday(d) ? Color.accentColor.opacity(0.06) : .clear)
                            }
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.top, 8)
                    .frame(height: hourHeight * 24 + 8, alignment: .top)
                }
                .onAppear { proxy.scrollTo(days.contains { cal.isDateInToday($0) } ? max(0, nowHour - 2) : 7, anchor: .top) }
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
    private static let minHeight: Double = 20

    private struct Placed: Identifiable {
        let event: Event
        let top: Double
        let height: Double
        var lane = 0
        var lanes = 1
        var span = 1
        var id: String { event.id }
    }

    var body: some View {
        let cal = Calendar.current
        let dayStart = cal.startOfDay(for: day)
        let placed = layout(dayStart, events.filter { !Self.isShort($0) })
        let tags = tags(dayStart, events.filter(Self.isShort))
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                ForEach(placed) { p in
                    let width = geo.size.width / CGFloat(p.lanes)
                    WeekEvent(event: p.event, height: p.height, narrow: width * CGFloat(p.span) < 72, past: p.event.end <= now)
                        .frame(width: max(0, width * CGFloat(p.span) - 2), height: max(0, p.height - 1))
                        .offset(x: CGFloat(p.lane) * width + 1, y: p.top)
                }
                ForEach(tags, id: \.0.id) { e, y in
                    let width = min(120, geo.size.width * 0.6)
                    ShortTag(event: e, past: e.end <= now)
                        .frame(width: width, height: Self.tagHeight)
                        .offset(x: geo.size.width - width - 1, y: y)
                }
                if cal.isDateInToday(day) {
                    let y = now.timeIntervalSince(dayStart) / 3600 * hourHeight
                    Rectangle().fill(.red).frame(height: 2).offset(y: y - 1)
                    Circle().fill(.red).frame(width: 8, height: 8).offset(x: -4, y: y - 4)
                }
            }
        }
    }

    private static let tagHeight: Double = 16

    private static func isShort(_ e: Event) -> Bool { e.end.timeIntervalSince(e.start) < 20 * 60 }

    private func tags(_ dayStart: Date, _ shorts: [Event]) -> [(Event, Double)] {
        var bottom = -Double.infinity
        return shorts.sorted { $0.start < $1.start }.map { e in
            let y = max(max(0, e.start.timeIntervalSince(dayStart)) / 3600 * hourHeight, bottom + 1)
            bottom = y + Self.tagHeight
            return (e, y)
        }
    }

    private func layout(_ dayStart: Date, _ events: [Event]) -> [Placed] {
        var items = events.sorted { ($0.start, $1.end) < ($1.start, $0.end) }.map { e -> Placed in
            let top = max(0, e.start.timeIntervalSince(dayStart)) / 3600 * hourHeight
            let bottom = min(24 * 3600, e.end.timeIntervalSince(dayStart)) / 3600 * hourHeight
            return Placed(event: e, top: top, height: max(Self.minHeight, bottom - top))
        }
        var group: [Int] = []
        var groupBottom = -Double.infinity
        func close() {
            let count = (group.map { items[$0].lane }.max() ?? 0) + 1
            for i in group {
                items[i].lanes = count
                var span = 1
                while items[i].lane + span < count, !group.contains(where: { j in
                    j != i && items[j].lane == items[i].lane + span
                        && items[j].top < items[i].top + items[i].height && items[j].top + items[j].height > items[i].top
                }) { span += 1 }
                items[i].span = span
            }
            group = []
        }
        for i in items.indices {
            if items[i].top >= groupBottom { close() }
            var lane = 0
            while group.contains(where: { items[$0].lane == lane && items[$0].top + items[$0].height > items[i].top }) { lane += 1 }
            items[i].lane = lane
            group.append(i)
            groupBottom = max(groupBottom, items[i].top + items[i].height)
        }
        close()
        return items
    }
}

private struct ShortTag: View {
    let event: Event
    let past: Bool
    @State private var detail = false

    var body: some View {
        Text(event.title)
            .font(.caption2.weight(.medium))
            .lineLimit(1)
            .padding(.horizontal, 6)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
            .background(event.color.opacity(0.55))
            .background(Color(nsColor: .windowBackgroundColor))
            .clipShape(Capsule())
            .opacity(past ? 0.55 : 1)
            .contentShape(Rectangle())
            .onTapGesture { detail = true }
            .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
            .help("\(event.title) · \(Fmt.time.string(from: event.start))")
    }
}

private struct WeekEvent: View {
    let event: Event
    let height: Double
    let narrow: Bool
    let past: Bool
    @State private var detail = false
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let compact = height < 34
        HStack(spacing: 0) {
            RoundedRectangle(cornerRadius: 1.5).fill(event.color).frame(width: 3)
            VStack(alignment: .leading, spacing: 0) {
                Text(event.title)
                    .font(.caption.weight(.semibold))
                    .lineLimit(compact || narrow ? 1 : (height > 60 ? 3 : 2))
                    .truncationMode(.tail)
                    .strikethrough(event.declined)
                if !compact {
                    Text(Fmt.time.string(from: event.start)).font(.caption2).foregroundStyle(.secondary).lineLimit(1)
                }
            }
            .padding(.leading, 5)
            .padding(.trailing, 3)
            .padding(.vertical, compact ? 0 : 3)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: compact ? .leading : .topLeading)
        }
        .background(event.color.opacity(event.declined ? 0.12 : (scheme == .dark ? 0.38 : 0.22)))
        .background(Color(nsColor: .windowBackgroundColor))
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .opacity(past || event.declined ? 0.55 : 1)
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
        .help("\(event.title) · \(event.timeLabel())")
    }
}
