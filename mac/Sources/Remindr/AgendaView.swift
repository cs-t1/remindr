import RemindrCore
import SwiftUI

struct AgendaView: View {
    @Environment(Store.self) private var store
    @Environment(Nav.self) private var nav
    var drag: WeekDrag?
    @AppStorage("hourHeight") private var hourHeight = 52.0

    var body: some View {
        let cal = Calendar.current
        if !nav.search.trimmingCharacters(in: .whitespaces).isEmpty {
            SearchResults(query: nav.search)
        } else {
            switch nav.mode {
            case .day, .week:
                let start = nav.gridStart
                let count = nav.mode == .day ? 1 : 7
                let end = cal.date(byAdding: .day, value: count, to: start)!
                WeekGrid(start: start, count: count, hourHeight: $hourHeight, drag: drag, onStep: { nav.scroll($0) })
                    .overlay(alignment: .topTrailing) {
                        if store.now >= start && store.now < end { NextCard().padding(.top, 6).padding(.trailing, 10) }
                    }
            case .month:
                MonthGrid()
            case .list:
                AgendaList(from: nav.anchor)
            }
        }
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
    var copy = false
}

private struct WeekGrid: View {
    @Environment(Store.self) private var store
    let start: Date
    var count = 7
    @Binding var hourHeight: Double
    @State var drag: WeekDrag?
    var onStep: (Int) -> Void = { _ in }
    @State private var pinchBase: Double?
    @State private var scroller = Scroller()
    @State private var live = LiveDrag()
    private let gutter: CGFloat = 44
    private var buffer: Int { count == 1 ? 3 : 7 }

    var body: some View {
        GeometryReader { outer in
            grid(colW: max(1, (outer.size.width - gutter * 2) / CGFloat(count)))
        }
    }

    private func strip<Cell: View>(_ colW: CGFloat, _ days: [Date], @ViewBuilder _ cell: @escaping (Int, Date) -> Cell) -> some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(Array(days.enumerated()), id: \.element) { i, d in
                cell(i, d).frame(width: colW)
            }
        }
        .fixedSize(horizontal: true, vertical: false)
        .modifier(Shifted(scroller: scroller, base: -CGFloat(buffer) * colW))
        .frame(width: colW * CGFloat(count), alignment: .leading)
        .clipped()
    }

    private func scroll(_ dx: CGFloat, _ colW: CGFloat) {
        guard drag == nil else { return }
        var x = scroller.x + dx
        let room = CGFloat(buffer - 1) * colW
        var steps = 0
        if abs(x) > room {
            steps = -Int(x / colW)
            x += CGFloat(steps) * colW
        }
        var t = Transaction()
        t.disablesAnimations = true
        withTransaction(t) {
            scroller.x = x
            if steps != 0 { onStep(steps) }
        }
    }

    private func settle(_ colW: CGFloat) {
        let n = Int((scroller.x / colW).rounded())
        let target = CGFloat(n) * colW
        withAnimation(.snappy(duration: 0.28)) {
            scroller.x = target
        } completion: {
            guard n != 0, scroller.x == target else { return }
            var t = Transaction()
            t.disablesAnimations = true
            withTransaction(t) {
                scroller.x = 0
                onStep(-n)
            }
        }
    }

    @ViewBuilder private func grid(colW: CGFloat) -> some View {
        let cal = Calendar.current
        let all = (-buffer..<count + buffer).map { cal.date(byAdding: .day, value: $0, to: start)! }
        let days = Array(all[buffer..<buffer + count])
        let events = store.visible
        let now = store.now
        let todayIndex = all.firstIndex { cal.isDateInToday($0) }
        let todayShown = days.contains { cal.isDateInToday($0) }
        let nowY = now.timeIntervalSince(cal.startOfDay(for: now)) / 3600 * hourHeight
        let preview = drag.flatMap { plan($0, days: days, events: events) }
        let allDays = all.map { d in events.filter { $0.occurs(on: d) && ($0.allDay || $0.covers(d)) } }
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                Spacer().frame(width: gutter)
                strip(colW, all) { _, d in
                    DayHeader(day: d, wide: count == 1)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                        .overlay(alignment: .leading) { Rectangle().fill(Theme.line).frame(width: 1) }
                }
                Spacer().frame(width: gutter)
            }
            .frame(height: 46)
            if allDays.contains(where: { !$0.isEmpty }) {
                HStack(alignment: .top, spacing: 0) {
                    Text("all-day")
                        .font(.system(size: 9.5))
                        .foregroundStyle(.secondary)
                        .frame(width: gutter - 6, alignment: .trailing)
                        .padding(.trailing, 6)
                        .padding(.top, 5)
                    strip(colW, all) { i, _ in
                        VStack(spacing: 2) {
                            ForEach(allDays[i].prefix(3)) { AllDayBanner(event: $0) }
                            if allDays[i].count > 3 {
                                Text("+\(allDays[i].count - 3) more").font(.system(size: 9.5)).foregroundStyle(.secondary).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 6)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(3)
                        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
                        .overlay(alignment: .leading) { Rectangle().fill(Theme.line).frame(width: 1) }
                    }
                    Spacer().frame(width: gutter)
                }
                .fixedSize(horizontal: false, vertical: true)
            }
            Rectangle().fill(Theme.line).frame(height: 1)
            ScrollViewReader { proxy in
                ScrollView {
                    ZStack(alignment: .topLeading) {
                        HStack(spacing: 0) {
                            Spacer().frame(width: gutter)
                            strip(colW, all) { _, d in
                                (cal.isDateInToday(d) ? Theme.today : Color.clear).frame(height: hourHeight * 24)
                            }
                            Spacer().frame(width: gutter)
                        }
                        VStack(spacing: 0) {
                            ForEach(0..<24, id: \.self) { h in
                                let hidden = h == 0 || (todayShown && abs(nowY - Double(h) * hourHeight) < 11)
                                HStack(alignment: .top, spacing: 0) {
                                    hourLabel(h, hidden: hidden).frame(width: gutter - 8, alignment: .trailing).padding(.trailing, 8)
                                    Rectangle().fill(Theme.line).frame(height: 1)
                                    hourLabel(h, hidden: hidden).frame(width: gutter - 8, alignment: .leading).padding(.leading, 8)
                                }
                                .frame(height: hourHeight, alignment: .top)
                                .id(h)
                            }
                        }
                        HStack(alignment: .top, spacing: 0) {
                            Spacer().frame(width: gutter, height: 1)
                            strip(colW, all) { i, d in
                                DayColumn(
                                    day: d, index: i - buffer, count: count,
                                    events: shown(on: d, events: events, preview: preview),
                                    hourHeight: hourHeight, now: now,
                                    preview: preview.flatMap { $0.to == d ? $0 : nil },
                                    dragging: drag != nil,
                                    floating: drag?.edit == .move && preview?.from == d ? preview?.own ?? [] : [],
                                    floatOK: preview?.ok ?? true,
                                    landing: landing(on: d, events: events, preview: preview),
                                    planned: drag?.edit == .move ? preview?.spans ?? [:] : [:],
                                    live: live,
                                    drag: $drag, end: finish
                                )
                                .frame(height: hourHeight * 24)
                                .overlay(alignment: .leading) { Rectangle().fill(Theme.line).frame(width: 1) }
                                .zIndex(preview?.from == d ? 2 : preview?.to == d ? 1 : 0)
                            }
                            Spacer().frame(width: gutter, height: 1)
                        }
                        if let todayIndex {
                            NowLine(time: now, scroller: scroller, base: CGFloat(todayIndex - buffer) * colW, column: colW, width: colW * CGFloat(count), gutter: gutter)
                                .frame(height: 12)
                                .offset(y: nowY - 6)
                                .allowsHitTesting(false)
                                .zIndex(3)
                        }
                    }
                    .frame(height: hourHeight * 24, alignment: .top)
                    .padding(.vertical, 8)
                }
                .onAppear {
                    if let d = drag, let e = events.first(where: { $0.id == d.id }) {
                        proxy.scrollTo(max(0, cal.component(.hour, from: e.start) - 2), anchor: .top)
                    } else {
                        proxy.scrollTo(todayShown ? max(0, cal.component(.hour, from: now) - 3) : 7, anchor: .top)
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
                        .background(preview.ok ? AnyShapeStyle(Theme.card) : AnyShapeStyle(Color.red.gradient), in: Capsule())
                        .shadow(color: .black.opacity(0.2), radius: 10, y: 4)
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
        .background(SwipeCatcher(onDelta: { scroll($0, colW) }, onEnd: { settle(colW) }))
        .onAppear {
            if let d = drag, d.edit == .move, live.dx == 0, live.dy == 0 {
                live.dx = CGFloat(d.days) * colW
                live.dy = d.minutes / 60 * hourHeight
            }
        }
    }

    private func hourLabel(_ h: Int, hidden: Bool) -> some View {
        let date = Calendar.current.date(bySettingHour: h, minute: 0, second: 0, of: start)!
        return Text(Fmt.hour.string(from: date))
            .font(.system(size: 10, weight: .medium))
            .monospacedDigit()
            .foregroundStyle(.secondary)
            .offset(y: -6)
            .opacity(hidden ? 0 : 1)
    }

    private func timed(_ events: [Event], on d: Date) -> [Event] {
        events.filter { !$0.allDay && $0.occurs(on: d) && !$0.covers(d) }
    }

    private func shown(on d: Date, events: [Event], preview: DragPreview?) -> [Event] {
        var list = timed(events, on: d)
        guard let preview, let drag else { return list }
        let moving = drag.edit == .move
        if preview.to == d {
            if !moving { list += preview.carried }
            list = list.map { e in moving && preview.own.contains(e.id) ? e : (preview.spans[e.id].map { e.moved($0.start, $0.end) } ?? e) }
        }
        return list
    }

    private func landing(on d: Date, events: [Event], preview: DragPreview?) -> [Event] {
        guard let preview, let drag, drag.edit == .move, preview.to == d else { return [] }
        let base = preview.from == preview.to ? timed(events, on: d).filter { preview.own.contains($0.id) } : preview.carried
        return base.compactMap { e in preview.spans[e.id].map { e.moved($0.start, $0.end) } }
    }

    private func finish() {
        let days = (0..<count).map { Calendar.current.date(byAdding: .day, value: $0, to: start)! }
        defer {
            withAnimation(.snappy(duration: 0.22)) {
                live.dx = 0
                live.dy = 0
                drag = nil
            }
        }
        guard let d = drag, let p = plan(d, days: days, events: store.visible) else { return }
        if p.ok && p.copy {
            if let held = store.visible.first(where: { $0.id == d.id }), let at = p.spans[d.id]?.start, at != held.start { store.duplicate(held, to: at) }
        } else if p.ok {
            if !p.moves.isEmpty { store.reflow(p.moves) }
        } else if let note = p.note {
            store.toast = note
        }
    }

    private func plan(_ drag: WeekDrag, days: [Date], events: [Event]) -> DragPreview? {
        let cal = Calendar.current
        guard let held = events.first(where: { $0.id == drag.id }) else { return nil }
        if let main = behindMain(of: held, events) { return planBehind(drag, main: main, held: held, events: events) }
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
        func minutes(_ d: Date) -> Int { Int((d.timeIntervalSince(to) / 60).rounded()) }
        let horizon = min(Reflow.day + 12 * 60, max(Reflow.day, pool.map { minutes($0.0.end) }.max() ?? Reflow.day))
        var rules = pool.map { pair in fixedRule(pair.1, day: to, events: events) ?? store.rule(pair.1) }
        if horizon > Reflow.day {
            let next = cal.date(byAdding: .day, value: 1, to: to)!
            let ids = Set(pool.map(\.0.id))
            for e in timed(events, on: next) where movable(e) && !ids.contains(e.id) && e.start >= next && minutes(e.start) < horizon {
                pool.append((e, e))
                rules.append(FlexRule(.fixed, Limits(), "it's the next morning", locked: true))
            }
        }
        var members = pool.enumerated().map { i, pair in
            Member(id: i, span: Span(minutes(pair.0.start), minutes(pair.0.end)), flex: rules[i].flex, limits: rules[i].limits, group: behindMain(of: pair.1, events) == nil ? pair.0.group?.id : nil)
        }
        guard let heldIndex = pool.firstIndex(where: { $0.0.id == held.id }) else { return nil }
        let copy = NSEvent.modifierFlags.contains(.command) && drag.edit == .move
        p.copy = copy
        let overlap = copy || NSEvent.modifierFlags.contains(.option)
        if copy { members = members.filter { $0.id == heldIndex }.map { Member(id: $0.id, span: $0.span, flex: $0.flex == .attached ? .free : $0.flex, limits: $0.limits) } }
        let ownMembers = GroupReflow.groupOf(members, heldIndex)
        let ownIds = Set(ownMembers.map(\.id))
        let ownSpan = Span(ownMembers.map(\.span.start).min()!, ownMembers.map(\.span.end).max()!)
        members = overlap ? ownMembers : members.filter { ownIds.contains($0.id) || $0.flex != .fixed || !$0.span.overlaps(ownSpan) }
        let delta = Reflow.snap(drag.minutes)
        let reach = GroupReflow.reach(members, held: heldIndex, edit: drag.edit, delta: delta, dayEnd: horizon)
        let r = reach.plan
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
        p.note = copy ? "Copy \(held.title) here (⌘)" : overlap ? "Overlapping, nothing moves aside (⌥)" : reach.passed.map { "Jumps past \(pool[$0].0.title)" } ?? limitNote(r.limit, rules[r.lead], lead)
        for (i, pair) in pool.enumerated() {
            guard let s = p.spans[pair.0.id], s.start != pair.1.start || s.end != pair.1.end else { continue }
            p.moves.append((pair.1, s.start, s.end))
        }
        p.moves.sort { a, _ in a.0.id == lead.id }
        if delta == 0 && drag.days == 0 { p.note = nil }
        return p
    }

    private func behindMain(of e: Event, _ events: [Event]) -> Event? {
        let movableBehind = { (x: Event) in DayColumn.behind(x) && x.end.timeIntervalSince(x.start) < 86400 && !x.allDay }
        if movableBehind(e) { return e }
        guard let g = e.group, g.secondary else { return nil }
        return events.first { $0.id != e.id && $0.group == GroupTag(id: g.id, secondary: false) && movableBehind($0) }
    }

    private func fixedRule(_ e: Event, day: Date, events: [Event]) -> FlexRule? {
        if e.start < day { return FlexRule(.fixed, Limits(), "it started the day before", locked: true) }
        if let main = behindMain(of: e, events), main.id != e.id { return FlexRule(.fixed, Limits(), "it's travel for \(main.title), drag that instead", locked: true) }
        return nil
    }

    private func planBehind(_ drag: WeekDrag, main: Event, held: Event, events: [Event]) -> DragPreview? {
        let cal = Calendar.current
        let from = cal.startOfDay(for: main.start)
        let to = cal.date(byAdding: .day, value: drag.days, to: from)!
        var p = DragPreview(from: from, to: to)
        let legs = main.group.map { g in timed(events, on: from).filter { $0.id != main.id && $0.group?.id == g.id } } ?? []
        let own = [main] + legs
        p.own = Set(own.map(\.id))
        if held.id != main.id && drag.edit != .move {
            p.note = "\(held.title) follows \(main.title): resize that instead"
            p.blocker = held.id
            return p
        }
        func minutes(_ d: Date) -> Int { Int((d.timeIntervalSince(to) / 60).rounded()) }
        func date(_ m: Int) -> Date { to.addingTimeInterval(TimeInterval(m * 60)) }
        func shifted(_ e: Event) -> Event {
            drag.days == 0 ? e : e.moved(cal.date(byAdding: .day, value: drag.days, to: e.start)!, cal.date(byAdding: .day, value: drag.days, to: e.end)!)
        }
        if drag.days != 0 { p.carried = own.map(shifted) }
        let delta = Reflow.snap(drag.minutes)
        let m = shifted(main)
        let was = Span(minutes(m.start), minutes(m.end))
        let now = switch drag.edit {
        case .move: Span(was.start + delta, was.end + delta)
        case .start: Span(min(was.start + delta, was.end - Reflow.minLength), was.end)
        case .end: Span(was.start, max(was.end + delta, was.start + Reflow.minLength))
        }
        var spans: [String: Span] = [main.id: now]
        var originals: [String: Span] = [:]
        for l in legs {
            let b = shifted(l)
            let s = Span(minutes(b.start), minutes(b.end))
            let by = s.start < was.start ? now.start - was.start : now.end - was.end
            originals[l.id] = s
            spans[l.id] = Span(s.start + by, s.end + by)
        }
        if spans.values.contains(where: { $0.start < 0 || $0.end > Reflow.day }) {
            p.note = "That would leave the day"
            p.blocker = main.id
            for (id, sp) in spans { p.spans[id] = DateInterval(start: date(sp.start), end: date(sp.end)) }
            return p
        }
        let movable = { (e: Event) in !e.declined && !DayColumn.behind(e) && !DayColumn.isShort(e) }
        let others = timed(events, on: to).filter(movable).filter { !p.own.contains($0.id) }
        let rules = others.map { fixedRule($0, day: to, events: events) ?? store.rule($0) }
        var current = others.map { Span(minutes($0.start), minutes($0.end)) }
        let overlap = NSEvent.modifierFlags.contains(.option)
        var placedLegs: [Span] = []
        if !overlap {
            for l in legs.sorted(by: { spans[$0.id]!.start < spans[$1.id]!.start }) {
                let target = spans[l.id]!
                let orig = originals[l.id]!
                var members = others.enumerated().map { i, o in
                    Member(id: i, span: current[i], flex: rules[i].flex, limits: rules[i].limits, group: behindMain(of: o, events) == nil ? o.group?.id : nil)
                }
                let legId = members.count
                members.append(Member(id: legId, span: orig, flex: .free))
                for (k, w) in placedLegs.enumerated() { members.append(Member(id: legId + 1 + k, span: w, flex: .fixed)) }
                let r = GroupReflow.plan(members, held: legId, edit: .move, delta: target.start - orig.start)
                if let b = r.blocker {
                    p.blocker = b < others.count ? others[b].id : main.id
                    p.note = b < others.count ? "No room for \(l.title): \(others[b].title) \(rules[b].flex == .fixed ? "stays put: \(rules[b].why)" : "can't move out of the way")" : "That doesn't fit"
                    for (id, sp) in spans { p.spans[id] = DateInterval(start: date(sp.start), end: date(sp.end)) }
                    return p
                }
                for (i, sp) in r.placed where i < others.count { current[i] = sp }
                placedLegs.append(target)
            }
        }
        p.ok = true
        for (id, sp) in spans { p.spans[id] = DateInterval(start: date(sp.start), end: date(sp.end)) }
        for e in own {
            let sp = spans[e.id]!
            let s = date(sp.start), en = date(sp.end)
            if s != e.start || en != e.end { p.moves.append((e, s, en)) }
        }
        for (i, o) in others.enumerated() where current[i] != Span(minutes(o.start), minutes(o.end)) {
            p.spans[o.id] = DateInterval(start: date(current[i].start), end: date(current[i].end))
            p.moves.append((o, date(current[i].start), date(current[i].end)))
        }
        p.note = overlap ? "Overlapping, nothing moves aside (⌥)" : nil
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
        let l = members.first { $0.id == b }?.limits ?? Limits()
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
    let floating: Set<String>
    let floatOK: Bool
    let landing: [Event]
    let planned: [String: DateInterval]
    let live: LiveDrag
    @Binding var drag: WeekDrag?
    let end: () -> Void
    @State private var dropping = false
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
        let blocks = events.filter { !Self.isShort($0) && !Self.behind($0) }
        let placed = layout(dayStart, blocks.filter { !floating.contains($0.id) }) + layout(dayStart, blocks.filter { floating.contains($0.id) })
        let tags = tags(dayStart, events.filter { Self.isShort($0) && !Self.behind($0) })
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                ForEach(landing) { e in
                    let top = max(0, e.start.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    let bottom = min(24 * 3600, e.end.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    let tint = floatOK ? e.color : Color.red
                    RoundedRectangle(cornerRadius: 4, style: .continuous)
                        .fill(tint.opacity(0.12))
                        .overlay(RoundedRectangle(cornerRadius: 4, style: .continuous).strokeBorder(tint.opacity(0.8), style: StrokeStyle(lineWidth: 1.5, dash: [4, 3])))
                        .frame(width: max(0, geo.size.width - 2), height: max(0, bottom - top - 1))
                        .offset(x: 1, y: top)
                        .allowsHitTesting(false)
                }
                ForEach(behind) { e in
                    let top = max(0, e.start.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    let bottom = min(24 * 3600, e.end.timeIntervalSince(dayStart)) / 3600 * hourHeight
                    let floats = floating.contains(e.id)
                    let lifted = floats || (preview?.own.contains(e.id) ?? false)
                    let sized = e.end.timeIntervalSince(e.start) < 86400 && !e.allDay && (!dragging || lifted) && bottom - top >= 28
                    BehindBlock(event: e, lifted: lifted, refused: lifted && (floats ? !floatOK : preview?.ok == false), resizable: sized, resize: { edit, dy in
                        set(WeekDrag(id: e.id, edit: edit, minutes: Double(Reflow.snap(dy / hourHeight * 60)), days: 0))
                    }, end: end)
                        .frame(width: geo.size.width - 2, height: max(0, bottom - top - 1))
                        .gesture(
                            DragGesture(minimumDistance: 4, coordinateSpace: .global)
                                .onChanged { v in
                                    guard e.end.timeIntervalSince(e.start) < 86400, !e.allDay else { return }
                                    follow(v.translation)
                                    let raw = Int((v.translation.width / max(1, geo.size.width)).rounded())
                                    set(WeekDrag(id: e.id, edit: .move, minutes: Double(Reflow.snap(v.translation.height / hourHeight * 60)), days: min(count - 1 - index, max(-index, raw))))
                                }
                                .onEnded { _ in end() }
                        )
                        .offset(x: 1, y: top)
                        .modifier(Follow(live: live, on: floats))
                        .zIndex(floats ? 3 : 0)
                }
                ForEach(placed) { p in
                    let width = geo.size.width / CGFloat(p.lanes)
                    let rule = store.rule(p.event)
                    let floats = floating.contains(p.event.id)
                    let lifted = floats || (preview?.own.contains(p.event.id) ?? false)
                    WeekEvent(
                        event: p.event, height: p.height, narrow: width * CGFloat(p.span) < 72, past: p.event.end <= now,
                        lifted: lifted, refused: lifted && (floats ? !floatOK : preview?.ok == false), blocking: preview?.blocker == p.event.id && !lifted,
                        locked: rule.flex == .fixed && p.event.end > now, resizable: (!dragging || lifted) && rule.flex != .fixed && rule.flex != .attached && p.height >= 28,
                        attached: rule.flex == .attached,
                        planned: floats ? planned[p.event.id] : nil,
                        resize: { edit, dy in
                            set(WeekDrag(id: p.event.id, edit: edit, minutes: Double(Reflow.snap(dy / hourHeight * 60)), days: 0))
                        },
                        end: end
                    )
                    .frame(width: max(0, width * CGFloat(p.span) - 2), height: max(0, p.height - 1))
                    .gesture(
                        DragGesture(minimumDistance: 4, coordinateSpace: .global)
                            .onChanged { v in
                                follow(v.translation)
                                let raw = Int((v.translation.width / max(1, geo.size.width)).rounded())
                                set(WeekDrag(id: p.event.id, edit: .move, minutes: Double(Reflow.snap(v.translation.height / hourHeight * 60)), days: min(count - 1 - index, max(-index, raw))))
                            }
                            .onEnded { _ in end() }
                    )
                    .offset(x: CGFloat(p.lane) * width + 1, y: p.top)
                    .modifier(Follow(live: live, on: floats))
                    .zIndex(floats ? 3 : lifted ? 2 : 0)
                }
                ForEach(tags, id: \.0.id) { e, y in
                    ShortTag(event: e, past: e.end <= now)
                        .frame(width: max(0, geo.size.width - 4), height: Self.tagHeight)
                        .offset(x: 2, y: y)
                        .zIndex(1)
                }
            }
            .animation(.snappy(duration: 0.18), value: events.map { [$0.start, $0.end] })
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .background {
                RoundedRectangle(cornerRadius: 4)
                    .fill(Color.accentColor.opacity(dropping ? 0.08 : 0))
                    .contentShape(Rectangle())
                    .dropDestination(for: String.self) { items, location in
                        guard let s = items.first, s.hasPrefix("task:"), let t = store.tasks.first(where: { $0.id == String(s.dropFirst(5)) }) else { return false }
                        let minutes = min(24 * 60 - 15, max(0, Reflow.snap(location.y / hourHeight * 60 - 15)))
                        store.timebox(t, at: dayStart.addingTimeInterval(TimeInterval(minutes * 60)))
                        return true
                    } isTargeted: { dropping = $0 }
            }
        }
    }

    private static let tagHeight: Double = 16

    private func set(_ d: WeekDrag) {
        if drag != d { drag = d }
    }

    private func follow(_ t: CGSize) {
        var tx = Transaction()
        tx.disablesAnimations = true
        withTransaction(tx) {
            live.dx = t.width
            live.dy = t.height
        }
    }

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
    @Environment(\.colorScheme) private var scheme
    let event: Event
    var lifted = false
    var refused = false
    var resizable = false
    var resize: (Edit, Double) -> Void = { _, _ in }
    var end: () -> Void = {}
    @State private var detail = false

    var body: some View {
        let tint = refused ? Color.red : event.color
        VStack(alignment: .trailing, spacing: 1) {
            HStack(spacing: 3) {
                if event.group != nil { Image(systemName: "link").font(.system(size: 7.5, weight: .bold)) }
                Text(event.title).font(.system(size: 10, weight: .semibold))
            }
            Text(event.timeLabel()).font(.system(size: 9)).monospacedDigit().opacity(0.8)
        }
        .foregroundStyle(tint)
        .lineLimit(1)
        .padding(.horizontal, 6)
        .padding(.vertical, 3)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topTrailing)
        .background(tint.deep(scheme).opacity(lifted ? 0.75 : scheme == .dark ? 0.45 : 0.3), in: RoundedRectangle(cornerRadius: 6, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 6, style: .continuous).strokeBorder(tint.opacity(lifted ? 0.8 : 0.4), style: StrokeStyle(lineWidth: lifted ? 1.5 : 1, dash: [3, 3])))
        .overlay(alignment: .top) { if resizable { ResizeHandle(edit: .start, resize: resize, end: end) } }
        .overlay(alignment: .bottom) { if resizable { ResizeHandle(edit: .end, resize: resize, end: end) } }
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
        .modifier(EventMenu(event: event))
        .help("\(event.title) · in the background, other blocks can sit on top")
    }
}

private struct EventMenu: ViewModifier {
    @Environment(Store.self) private var store
    let event: Event

    func body(content: Content) -> some View {
        content.contextMenu {
            let cal = Calendar.current
            Button("Duplicate") { store.duplicate(event, to: event.start) }
            Button("Duplicate to Tomorrow") { store.duplicate(event, to: cal.date(byAdding: .day, value: 1, to: event.start)!) }
            Button("Duplicate to Next Week") { store.duplicate(event, to: cal.date(byAdding: .day, value: 7, to: event.start)!) }
            Divider()
            Button("Open in Calendar") { store.openInCalendar(event) }
        }
    }
}

private struct ResizeHandle: View {
    let edit: Edit
    let resize: (Edit, Double) -> Void
    let end: () -> Void

    var body: some View {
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

private struct ShortTag: View {
    let event: Event
    let past: Bool
    @State private var detail = false
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        HStack(spacing: 4) {
            Rectangle().fill(event.color).frame(width: 2)
            Text(Fmt.time.string(from: event.start)).font(.system(size: 9.5, weight: .semibold)).monospacedDigit()
            Text(event.title).font(.system(size: 10, weight: .semibold)).strikethrough(event.declined)
            Spacer(minLength: 0)
        }
        .lineLimit(1)
        .padding(.trailing, 4)
        .foregroundStyle(event.color.ink(scheme))
        .background(event.color.deep(scheme, lift: true))
        .clipShape(RoundedRectangle(cornerRadius: 3, style: .continuous))
        .opacity(past || event.declined ? 0.5 : 1)
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
        .modifier(EventMenu(event: event))
        .help("\(event.title) · \(Fmt.time.string(from: event.start))")
    }
}


private struct DayHeader: View {
    let day: Date
    let wide: Bool

    var body: some View {
        let today = Calendar.current.isDateInToday(day)
        VStack(alignment: .leading, spacing: 0) {
            Text(day.formatted(.dateTime.weekday(wide ? .wide : .abbreviated)).uppercased())
                .font(.system(size: 9.5, weight: .semibold))
                .foregroundStyle(today ? Color.red : .secondary)
            Text("\(Calendar.current.component(.day, from: day))")
                .font(.system(size: 19, weight: today ? .semibold : .regular))
                .monospacedDigit()
                .foregroundStyle(today ? Color.white : .primary)
                .frame(minWidth: today ? 27 : nil, minHeight: 27)
                .background { if today { Circle().fill(Color.accentColor) } }
                .offset(x: today ? -4 : 0)
        }
        .padding(.leading, 8)
        .lineLimit(1)
    }
}

private struct AllDayBanner: View {
    let event: Event
    @State private var detail = false
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        Text(event.title)
            .font(.system(size: 10.5, weight: .semibold))
            .lineLimit(1)
            .padding(.horizontal, 6)
            .frame(maxWidth: .infinity, minHeight: 17, alignment: .leading)
            .foregroundStyle(event.color.ink(scheme))
            .background(event.color.deep(scheme, lift: true), in: RoundedRectangle(cornerRadius: 3, style: .continuous))
            .opacity(event.declined ? 0.5 : 1)
            .contentShape(Rectangle())
            .onTapGesture { detail = true }
            .popover(isPresented: $detail, arrowEdge: .bottom) { EventDetail(event: event, dismiss: { detail = false }) }
            .help(event.title)
    }
}

@MainActor
@Observable
private final class Scroller {
    var x: CGFloat = 0
}

@MainActor
@Observable
private final class LiveDrag {
    var dx: CGFloat = 0
    var dy: CGFloat = 0
}

private struct Follow: ViewModifier {
    let live: LiveDrag
    let on: Bool

    func body(content: Content) -> some View {
        content.offset(x: on ? live.dx : 0, y: on ? live.dy : 0)
    }
}

private struct Shifted: ViewModifier {
    let scroller: Scroller
    let base: CGFloat

    func body(content: Content) -> some View {
        content.offset(x: base + scroller.x)
    }
}

private struct NowLine: View {
    let time: Date
    let scroller: Scroller
    let base: CGFloat
    let column: CGFloat
    let width: CGFloat
    let gutter: CGFloat

    var body: some View {
        let x = base + scroller.x
        let from = max(0, x)
        let to = min(width, x + column)
        HStack(spacing: 0) {
            label.frame(width: gutter - 4, alignment: .trailing).padding(.trailing, 4)
            ZStack(alignment: .leading) {
                Rectangle().fill(Color.red.opacity(0.3)).frame(height: 1)
                if to > from {
                    Rectangle().fill(Color.red).frame(width: to - from, height: 2).offset(x: from)
                }
                if x >= 0 && x <= width {
                    Circle().fill(Color.red).frame(width: 9, height: 9).offset(x: x - 4.5)
                }
            }
            .frame(width: width)
            .frame(maxHeight: .infinity)
            label.frame(width: gutter - 4, alignment: .leading).padding(.leading, 4)
        }
    }

    private var label: some View {
        Text(Fmt.time.string(from: time))
            .font(.system(size: 9.5, weight: .bold))
            .monospacedDigit()
            .foregroundStyle(.red)
            .lineLimit(1)
            .minimumScaleFactor(0.8)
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
    var locked = false
    var resizable = false
    var attached = false
    var planned: DateInterval? = nil
    var resize: (Edit, Double) -> Void = { _, _ in }
    var end: () -> Void = {}
    @State private var detail = false
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let compact = height < 34
        let start = planned?.start ?? event.start
        let label = planned.map { "\(Fmt.time.string(from: $0.start)) – \(Fmt.time.string(from: $0.end))" } ?? event.timeLabel()
        let tint = refused ? Color.red : event.color
        let dark = scheme == .dark
        HStack(spacing: 0) {
            Rectangle().fill(tint).frame(width: 3)
            VStack(alignment: .leading, spacing: 1) {
                if compact {
                    HStack(spacing: 4) {
                        Text(Fmt.time.string(from: start)).font(.system(size: 10, weight: .semibold)).monospacedDigit()
                        Text(event.title).font(.system(size: 10.5, weight: .semibold)).strikethrough(event.declined)
                        Spacer(minLength: 0)
                        badges
                    }
                    .lineLimit(1)
                } else {
                    HStack(spacing: 3) {
                        Text(lifted ? label : Fmt.time.string(from: event.start))
                            .font(.system(size: 10, weight: .semibold))
                            .monospacedDigit()
                            .foregroundStyle(dark ? Color.white.opacity(0.8) : tint.ink(scheme).opacity(0.85))
                        if event.meet != nil { Image(systemName: "video.fill").font(.system(size: 7.5)).foregroundStyle(.secondary) }
                        Spacer(minLength: 0)
                        badges
                    }
                    .lineLimit(1)
                    Text(event.title)
                        .font(.system(size: 11, weight: .semibold))
                        .lineLimit(narrow ? 2 : max(1, Int((height - 20) / 14)))
                        .truncationMode(.tail)
                        .strikethrough(event.declined)
                    if let loc = event.location, !loc.isEmpty, height > 62, !narrow {
                        Text(loc).font(.system(size: 9.5)).foregroundStyle(.secondary).lineLimit(2)
                    }
                }
            }
            .padding(.leading, 5)
            .padding(.trailing, 4)
            .padding(.vertical, compact ? 0 : 3)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: compact ? .leading : .topLeading)
        }
        .foregroundStyle(tint.ink(scheme))
        .background(event.declined ? tint.opacity(0.1) : tint.deep(scheme, lift: lifted))
        .background(Theme.canvas)
        .clipShape(RoundedRectangle(cornerRadius: 4, style: .continuous))
        .overlay {
            let shape = RoundedRectangle(cornerRadius: 4, style: .continuous)
            if blocking {
                shape.strokeBorder(Color.red, style: StrokeStyle(lineWidth: 1.5, dash: [4, 3]))
            } else if lifted {
                shape.strokeBorder(tint, lineWidth: 1.5)
            } else if attached {
                shape.strokeBorder(tint.opacity(0.7), style: StrokeStyle(lineWidth: 1, dash: [3, 2]))
            }
        }
        .overlay(alignment: .top) { if resizable { handle(.start) } }
        .overlay(alignment: .bottom) { if resizable { handle(.end) } }
        .shadow(color: .black.opacity(lifted ? 0.3 : 0), radius: lifted ? 10 : 0, y: lifted ? 5 : 0)
        .scaleEffect(lifted ? 1.02 : 1)
        .opacity((past || event.declined) && !lifted ? 0.5 : 1)
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
        .modifier(EventMenu(event: event))
        .help("\(event.title) · \(event.timeLabel())")
    }

    @ViewBuilder private var badges: some View {
        if attached { Image(systemName: "link").font(.system(size: 7.5, weight: .bold)).foregroundStyle(.secondary) }
        if locked { Image(systemName: "lock.fill").font(.system(size: 7.5)).foregroundStyle(.secondary) }
    }

    private func handle(_ edit: Edit) -> some View {
        ResizeHandle(edit: edit, resize: resize, end: end)
    }

}
