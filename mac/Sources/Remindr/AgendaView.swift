import RemindrCore
import SwiftUI

struct AgendaView: View {
    @Environment(Store.self) private var store
    @State private var week: Bool

    private let preview: WeekDrag?

    init(week: Bool = false, drag: WeekDrag? = nil) {
        _week = State(initialValue: week)
        preview = drag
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
                WeekGrid(start: weekStart(), hourHeight: $hourHeight, drag: preview)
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

struct WeekDrag: Equatable {
    var id: String
    var edit: Edit
    var minutes: Double
    var days: Int
}

private struct DragPreview {
    var from: Date
    var to: Date
    var spans: [String: DateInterval] = [:]
    var carried: [Event] = []
    var own: Set<String> = []
    var ok = false
    var blocker: String?
    var note: String?
    var moves: [(Event, Date, Date)] = []
}

private struct WeekGrid: View {
    @Environment(Store.self) private var store
    let start: Date
    @Binding var hourHeight: Double
    @State var drag: WeekDrag?
    @State private var pinchBase: Double?
    private let gutter: CGFloat = 52

    var body: some View {
        let cal = Calendar.current
        let days = (0..<7).map { cal.date(byAdding: .day, value: $0, to: start)! }
        let events = store.visible
        let nowHour = cal.component(.hour, from: store.now)
        let preview = drag.flatMap { plan($0, days: days, events: events) }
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
                            ForEach(Array(days.enumerated()), id: \.element) { i, d in
                                DayColumn(
                                    day: d, index: i, count: days.count,
                                    events: shown(on: d, events: events, preview: preview),
                                    hourHeight: hourHeight, now: store.now,
                                    preview: preview.flatMap { $0.to == d ? $0 : nil },
                                    dragging: drag != nil,
                                    ghosts: preview.flatMap { $0.from == d && $0.to != d ? $0.own : nil } ?? [],
                                    drag: $drag, end: finish
                                )
                                .frame(maxWidth: .infinity)
                                .frame(height: hourHeight * 24)
                                .background(cal.isDateInToday(d) ? Color.accentColor.opacity(0.06) : .clear)
                                .zIndex(preview?.to == d ? 1 : 0)
                            }
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.top, 8)
                    .frame(height: hourHeight * 24 + 8, alignment: .top)
                }
                .onAppear {
                    if let d = drag, let e = events.first(where: { $0.id == d.id }) {
                        proxy.scrollTo(max(0, cal.component(.hour, from: e.start) - 2), anchor: .top)
                    } else {
                        proxy.scrollTo(days.contains { cal.isDateInToday($0) } ? max(0, nowHour - 2) : 7, anchor: .top)
                    }
                }
            }
            .overlay(alignment: .bottom) {
                if let preview, let note = preview.note {
                    Label(note, systemImage: preview.ok ? "arrow.up.and.down" : "nosign")
                        .font(.callout.weight(.medium))
                        .foregroundStyle(preview.ok ? Color.primary : Color.white)
                        .padding(.horizontal, 14)
                        .padding(.vertical, 8)
                        .background(preview.ok ? AnyShapeStyle(.regularMaterial) : AnyShapeStyle(Color.red.gradient), in: Capsule())
                        .shadow(color: .black.opacity(0.15), radius: 8, y: 3)
                        .padding(.bottom, 16)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.snappy(duration: 0.2), value: preview?.note)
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

    private func timed(_ events: [Event], on d: Date) -> [Event] {
        events.filter { !$0.allDay && $0.occurs(on: d) && !$0.covers(d) }
    }

    private func shown(on d: Date, events: [Event], preview: DragPreview?) -> [Event] {
        var list = timed(events, on: d)
        guard let preview else { return list }
        if preview.to == d {
            list += preview.carried
            list = list.map { e in preview.spans[e.id].map { e.moved($0.start, $0.end) } ?? e }
        }
        return list
    }

    private func finish() {
        let days = (0..<7).map { Calendar.current.date(byAdding: .day, value: $0, to: start)! }
        defer { drag = nil }
        guard let d = drag, let p = plan(d, days: days, events: store.visible) else { return }
        if p.ok {
            if !p.moves.isEmpty { store.reflow(p.moves) }
        } else if let note = p.note {
            store.toast = note
        }
    }

    private func plan(_ drag: WeekDrag, days: [Date], events: [Event]) -> DragPreview? {
        let cal = Calendar.current
        guard let held = events.first(where: { $0.id == drag.id }) else { return nil }
        let from = cal.startOfDay(for: held.start)
        let to = cal.date(byAdding: .day, value: drag.days, to: from)!
        var p = DragPreview(from: from, to: to)
        let movable = { (e: Event) in !e.declined && !DayColumn.behind(e) && !DayColumn.isShort(e) }
        let source = timed(events, on: from).filter(movable)
        let own = held.group.map { g in source.filter { $0.group?.id == g.id } } ?? [held]
        p.own = Set(own.map(\.id))
        var pool: [(Event, Event)] = []
        if drag.days == 0 {
            pool = source.map { ($0, $0) }
        } else {
            p.carried = own.map { $0.moved(cal.date(byAdding: .day, value: drag.days, to: $0.start)!, cal.date(byAdding: .day, value: drag.days, to: $0.end)!) }
            pool = zip(p.carried, own).map { ($0, $1) } + timed(events, on: to).filter(movable).filter { !p.own.contains($0.id) }.map { ($0, $0) }
        }
        let rules = pool.map { store.rule($0.1) }
        func minutes(_ d: Date) -> Int { Int((d.timeIntervalSince(to) / 60).rounded()) }
        let members = pool.enumerated().map { i, pair in
            Member(id: i, span: Span(minutes(pair.0.start), minutes(pair.0.end)), flex: rules[i].flex, limits: rules[i].limits, group: pair.0.group?.id)
        }
        guard let heldIndex = pool.firstIndex(where: { $0.0.id == held.id }) else { return nil }
        let delta = Reflow.snap(drag.minutes)
        let r = GroupReflow.plan(members, held: heldIndex, edit: drag.edit, delta: delta)
        let lead = pool[r.lead].0
        if rules[r.lead].flex == .fixed {
            p.note = "\(lead.title) stays put: \(rules[r.lead].why)"
            p.blocker = lead.id
            return p
        }
        for (i, span) in r.placed {
            p.spans[pool[i].0.id] = DateInterval(start: to.addingTimeInterval(TimeInterval(span.start * 60)), end: to.addingTimeInterval(TimeInterval(span.end * 60)))
        }
        p.ok = r.ok
        if let b = r.blocker {
            p.blocker = pool[b].0.id
            p.note = refusal(r, pool.map(\.0), members, rules)
            return p
        }
        p.note = limitNote(r.limit, rules[r.lead], lead)
        for (i, pair) in pool.enumerated() {
            guard let s = p.spans[pair.0.id], s.start != pair.1.start || s.end != pair.1.end else { continue }
            p.moves.append((pair.1, s.start, s.end))
        }
        p.moves.sort { a, _ in a.0.id == lead.id }
        if delta == 0 && drag.days == 0 { p.note = nil }
        return p
    }

    private func clock(_ m: Int) -> String { String(format: "%02d:%02d", m / 60 % 24, m % 60) }

    private func limitNote(_ limit: Limit?, _ rule: FlexRule, _ e: Event) -> String? {
        switch limit {
        case .windowStart: "\(e.title) can't start before \(rule.limits.window.map { clock($0.start) } ?? "")"
        case .windowEnd: "\(e.title) can't end after \(rule.limits.window.map { clock($0.end) } ?? "")"
        case .drift: "\(e.title) can only move \(rule.limits.maxShift.map { $0 % 60 == 0 ? "\($0 / 60) h" : "\($0) min" } ?? "")"
        case .minLength: "\(e.title) can't be shorter than \(rule.limits.minLength) min"
        case .day: "Edge of the day"
        case nil: nil
        }
    }

    private func refusal(_ r: GroupPlan, _ events: [Event], _ members: [Member], _ rules: [FlexRule]) -> String {
        let b = r.blocker!
        let title = events[b].title
        let l = members[b].limits
        switch r.refusal {
        case .wall: return "\(title) stays put: \(rules[b].why)"
        case .outOfDay: return b == r.lead ? "That would leave the day" : "No room: \(title) would be pushed out of the day"
        case .window: return "No room: \(title) has to stay between \(l.window.map { clock($0.start) } ?? "") and \(l.window.map { clock($0.end) } ?? "")"
        case .drift: return "No room: \(title) can only move \(l.maxShift.map { $0 % 60 == 0 ? "\($0 / 60) h" : "\($0) min" } ?? "")"
        case .attached: return "\(title) follows \(events[r.lead].title): resize that instead"
        case nil: return "That doesn't fit"
        }
    }
}

private struct DayColumn: View {
    @Environment(Store.self) private var store
    let day: Date
    let index: Int
    let count: Int
    let events: [Event]
    let hourHeight: Double
    let now: Date
    let preview: DragPreview?
    let dragging: Bool
    let ghosts: Set<String>
    @Binding var drag: WeekDrag?
    let end: () -> Void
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
        let behind = events.filter(Self.behind)
        let placed = layout(dayStart, events.filter { !Self.isShort($0) && !Self.behind($0) })
        let tags = tags(dayStart, events.filter { Self.isShort($0) && !Self.behind($0) })
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                ForEach(behind) { e in
                    let top = max(0, e.start.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    let bottom = min(24 * 3600, e.end.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    BehindBlock(event: e)
                        .frame(width: geo.size.width - 2, height: max(0, bottom - top - 1))
                        .offset(x: 1, y: top)
                }
                ForEach(placed) { p in
                    let width = geo.size.width / CGFloat(p.lanes)
                    let rule = store.rule(p.event)
                    let lifted = preview?.own.contains(p.event.id) ?? false
                    let ghost = ghosts.contains(p.event.id)
                    WeekEvent(
                        event: p.event, height: p.height, narrow: width * CGFloat(p.span) < 72, past: p.event.end <= now,
                        lifted: lifted, refused: lifted && preview?.ok == false, blocking: preview?.blocker == p.event.id && !lifted,
                        wall: dragging && rule.flex == .fixed, resizable: (!dragging || lifted) && rule.flex != .fixed && rule.flex != .attached && p.height >= 28,
                        attached: rule.flex == .attached,
                        resize: { edit, dy in
                            drag = WeekDrag(id: p.event.id, edit: edit, minutes: dy / hourHeight * 60, days: 0)
                        },
                        end: end
                    )
                    .frame(width: max(0, width * CGFloat(p.span) - 2), height: max(0, p.height - 1))
                    .gesture(
                        DragGesture(minimumDistance: 4, coordinateSpace: .global)
                            .onChanged { v in
                                let raw = Int((v.translation.width / max(1, geo.size.width)).rounded())
                                drag = WeekDrag(id: p.event.id, edit: .move, minutes: v.translation.height / hourHeight * 60, days: min(count - 1 - index, max(-index, raw)))
                            }
                            .onEnded { _ in end() }
                    )
                    .opacity(ghost ? 0.3 : 1)
                    .offset(x: CGFloat(p.lane) * width + 1, y: p.top)
                    .zIndex(lifted ? 2 : 0)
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
            .animation(.snappy(duration: 0.18), value: events.map { [$0.start, $0.end] })
        }
    }

    private static let tagHeight: Double = 16

    static func isShort(_ e: Event) -> Bool { e.end.timeIntervalSince(e.start) < 20 * 60 }

    static func behind(_ e: Event) -> Bool { e.background || e.end.timeIntervalSince(e.start) >= 24 * 3600 }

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

private struct BehindBlock: View {
    let event: Event
    @State private var detail = false

    var body: some View {
        Text(event.title)
            .font(.caption2.weight(.medium))
            .foregroundStyle(event.color)
            .lineLimit(1)
            .padding(.horizontal, 6)
            .padding(.vertical, 3)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
            .background(event.color.opacity(0.07), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).strokeBorder(event.color.opacity(0.35), style: StrokeStyle(lineWidth: 1, dash: [3, 3])))
            .contentShape(Rectangle())
            .onTapGesture { detail = true }
            .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
            .help("\(event.title) · in the background, other blocks can sit on top")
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
    var lifted = false
    var refused = false
    var blocking = false
    var wall = false
    var resizable = false
    var attached = false
    var resize: (Edit, Double) -> Void = { _, _ in }
    var end: () -> Void = {}
    @State private var detail = false
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let compact = height < 34
        HStack(spacing: 0) {
            RoundedRectangle(cornerRadius: 1.5).fill(refused ? Color.red : event.color).frame(width: 3)
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 3) {
                    if wall { Image(systemName: "lock.fill").font(.system(size: 8)).foregroundStyle(.secondary) }
                    if attached && !compact { Image(systemName: "link").font(.system(size: 8, weight: .bold)).foregroundStyle(.secondary) }
                    Text(event.title)
                        .font(.caption.weight(.semibold))
                        .lineLimit(compact || narrow ? 1 : (height > 60 ? 3 : 2))
                        .truncationMode(.tail)
                        .strikethrough(event.declined)
                }
                if !compact {
                    Text(lifted ? event.timeLabel() : Fmt.time.string(from: event.start))
                        .font(.caption2.weight(lifted ? .semibold : .regular))
                        .monospacedDigit()
                        .foregroundStyle(lifted ? .primary : .secondary)
                        .lineLimit(1)
                }
            }
            .padding(.leading, 5)
            .padding(.trailing, 3)
            .padding(.vertical, compact ? 0 : 3)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: compact ? .leading : .topLeading)
        }
        .background((refused ? Color.red : event.color).opacity(event.declined ? 0.12 : (lifted ? (scheme == .dark ? 0.55 : 0.32) : (scheme == .dark ? 0.38 : 0.22))))
        .background(Color(nsColor: .windowBackgroundColor))
        .clipShape(RoundedRectangle(cornerRadius: 6, style: .continuous))
        .overlay {
            let shape = RoundedRectangle(cornerRadius: 6, style: .continuous)
            if blocking {
                shape.strokeBorder(Color.red, style: StrokeStyle(lineWidth: 1.5, dash: [4, 3]))
            } else if lifted {
                shape.strokeBorder(refused ? Color.red : event.color, lineWidth: 1.5)
            } else if attached {
                shape.strokeBorder(event.color.opacity(0.7), style: StrokeStyle(lineWidth: 1, dash: [3, 2]))
            }
        }
        .overlay(alignment: .top) { if resizable { handle(.start) } }
        .overlay(alignment: .bottom) { if resizable { handle(.end) } }
        .shadow(color: .black.opacity(lifted ? 0.22 : 0), radius: lifted ? 8 : 0, y: lifted ? 4 : 0)
        .scaleEffect(lifted ? 1.02 : 1)
        .opacity((past || event.declined) && !lifted ? 0.55 : 1)
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
        .help("\(event.title) · \(event.timeLabel())")
    }

    private func handle(_ edit: Edit) -> some View {
        Color.clear
            .frame(height: 6)
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
            .onHover { inside in
                if inside { NSCursor.resizeUpDown.push() } else { NSCursor.pop() }
            }
            .gesture(
                DragGesture(minimumDistance: 2, coordinateSpace: .global)
                    .onChanged { v in resize(edit, v.translation.height) }
                    .onEnded { _ in
                        NSCursor.pop()
                        end()
                    }
            )
    }
}
