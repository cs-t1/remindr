import AppKit
import RemindrCore
import SwiftUI

enum CalMode: String, CaseIterable, Identifiable {
    case day, week, month, list

    var id: String { rawValue }
    var title: String { rawValue.capitalized }
}

@MainActor
@Observable
final class Nav {
    var pane: Pane = .agenda
    var mode: CalMode = .week
    var anchor = Calendar.current.startOfDay(for: Date()) { didSet { dayOffset = 0 } }
    var dayOffset = 0
    var search = ""
    var quickAdd = false

    func weekStart(_ d: Date? = nil) -> Date {
        let d = d ?? anchor
        return Calendar.current.dateInterval(of: .weekOfYear, for: d)?.start ?? d
    }

    func show(_ day: Date, mode: CalMode? = nil) {
        anchor = Calendar.current.startOfDay(for: day)
        if let mode { self.mode = mode }
        pane = .agenda
        search = ""
    }

    var gridStart: Date {
        let cal = Calendar.current
        return mode == .day ? anchor : cal.date(byAdding: .day, value: dayOffset, to: weekStart())!
    }

    func scroll(_ n: Int) {
        switch mode {
        case .day: anchor = Calendar.current.date(byAdding: .day, value: n, to: anchor)!
        case .week: dayOffset += n
        case .month: anchor = Calendar.current.date(byAdding: .month, value: n, to: anchor)!
        case .list: break
        }
    }

    func shift(_ n: Int) {
        let cal = Calendar.current
        anchor = switch mode {
        case .day: cal.date(byAdding: .day, value: n, to: anchor)!
        case .week: cal.date(byAdding: .day, value: 7 * n, to: anchor)!
        case .month: cal.date(byAdding: .month, value: n, to: anchor)!
        case .list: cal.date(byAdding: .day, value: 30 * n, to: anchor)!
        }
    }
}

enum Theme {
    static let canvas = shade(light: 1.0, dark: 0.07)
    static let sidebar = shade(light: 0.955, dark: 0.105)
    static let today = shade(light: 0.975, dark: 0.1)
    static let card = shade(light: 1.0, dark: 0.15)
    static let line = Color(nsColor: NSColor(name: nil) { a in
        dark(a) ? NSColor(white: 1, alpha: 0.065) : NSColor(white: 0, alpha: 0.08)
    })

    static func dark(_ a: NSAppearance) -> Bool { a.bestMatch(from: [.darkAqua, .aqua]) == .darkAqua }

    static func shade(light: CGFloat, dark d: CGFloat) -> Color {
        Color(nsColor: NSColor(name: nil) { a in NSColor(white: dark(a) ? d : light, alpha: 1) })
    }
}

extension Color {
    private var hsb: (CGFloat, CGFloat, CGFloat) {
        let ns = NSColor(self).usingColorSpace(.sRGB) ?? .gray
        var h: CGFloat = 0, s: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        ns.getHue(&h, saturation: &s, brightness: &b, alpha: &a)
        return (h, s, b)
    }

    func deep(_ scheme: ColorScheme, lift: Bool = false) -> Color {
        let (h, s, b) = hsb
        if scheme == .dark {
            return Color(hue: h, saturation: min(1, s * 0.9 + 0.1), brightness: b * (lift ? 0.62 : 0.46))
        }
        return Color(hue: h, saturation: min(1, s * (lift ? 0.5 : 0.36)), brightness: min(1, 0.9 + b * 0.08))
    }

    func ink(_ scheme: ColorScheme) -> Color {
        let (h, s, b) = hsb
        return scheme == .dark ? .white : Color(hue: h, saturation: min(1, s * 1.1), brightness: b * 0.42)
    }
}

struct MainShell: View {
    @Environment(Store.self) private var store
    @Environment(Nav.self) private var nav
    var preview: WeekDrag?

    var body: some View {
        HStack(spacing: 0) {
            Sidebar()
                .focusEffectDisabled()
                .frame(width: 236)
                .background(Theme.sidebar)
            Rectangle().fill(Theme.line).frame(width: 1)
            VStack(spacing: 0) {
                HeaderBar()
                    .focusEffectDisabled()
                Group {
                    switch nav.pane {
                    case .today: TodayView()
                    case .agenda: AgendaView(drag: preview)
                    case .tasks: TasksView()
                    case .plan: PlanView()
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .background(Theme.canvas)
        }
        .ignoresSafeArea()
        .overlay(alignment: .bottom) { Toast() }
    }
}

private struct HeaderBar: View {
    @Environment(Store.self) private var store
    @Environment(Nav.self) private var nav

    var body: some View {
        @Bindable var nav = nav
        ZStack {
            HStack(spacing: 10) {
                if nav.pane == .agenda {
                    DateStepper()
                    let invites = store.visible.filter { $0.reply == .pending && $0.end > store.now }.count
                    if invites > 0 {
                        Button { nav.mode = .list; nav.anchor = Calendar.current.startOfDay(for: store.now) } label: {
                            Text("\(invites)")
                                .font(.system(size: 10, weight: .bold))
                                .foregroundStyle(.white)
                                .frame(minWidth: 18, minHeight: 18)
                                .background(Color.red, in: Circle())
                        }
                        .buttonStyle(.plain)
                        .help("\(invites) invitation\(invites == 1 ? "" : "s") waiting for an answer")
                    }
                } else {
                    Text(nav.pane == .agenda ? "Calendar" : nav.pane.title).font(.headline)
                }
                Spacer()
                Button { nav.quickAdd.toggle() } label: { Image(systemName: "plus") }
                    .buttonStyle(Chip())
                    .help("Quick Add (⌘N)")
                    .popover(isPresented: $nav.quickAdd, arrowEdge: .bottom) { QuickAddPopover(done: { nav.quickAdd = false }) }
                Button { store.refresh() } label: {
                    Image(systemName: "arrow.clockwise")
                        .rotationEffect(.degrees(store.refreshing ? 360 : 0))
                        .animation(store.refreshing ? .linear(duration: 0.8).repeatForever(autoreverses: false) : .default, value: store.refreshing)
                }
                .buttonStyle(Chip())
                .help("Reload calendars (⌘R)")
                if nav.pane == .agenda {
                    SearchField(text: $nav.search).frame(width: 190)
                }
            }
            if nav.pane == .agenda {
                PillPicker(selection: $nav.mode)
            }
        }
        .padding(.horizontal, 14)
        .frame(height: 40)
        .padding(.top, 2)
    }
}

private struct Chip: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 12, weight: .medium))
            .frame(minWidth: 26, minHeight: 24)
            .padding(.horizontal, 4)
            .background(.primary.opacity(configuration.isPressed ? 0.14 : 0.06), in: RoundedRectangle(cornerRadius: 7, style: .continuous))
            .contentShape(Rectangle())
    }
}

private struct DateStepper: View {
    @Environment(Nav.self) private var nav

    var body: some View {
        HStack(spacing: 0) {
            Button { nav.shift(-1) } label: { Image(systemName: "chevron.left").frame(width: 26, height: 24) }
            Rectangle().fill(Theme.line).frame(width: 1, height: 14)
            Button { nav.show(Date()) } label: { Text("Today").padding(.horizontal, 10).frame(height: 24) }
            Rectangle().fill(Theme.line).frame(width: 1, height: 14)
            Button { nav.shift(1) } label: { Image(systemName: "chevron.right").frame(width: 26, height: 24) }
        }
        .buttonStyle(.plain)
        .font(.system(size: 12, weight: .medium))
        .background(.primary.opacity(0.06), in: RoundedRectangle(cornerRadius: 7, style: .continuous))
    }
}

private struct PillPicker: View {
    @Binding var selection: CalMode
    @Namespace private var pill

    var body: some View {
        HStack(spacing: 2) {
            ForEach(CalMode.allCases) { m in
                Button { withAnimation(.snappy(duration: 0.2)) { selection = m } } label: {
                    Text(m.title)
                        .font(.system(size: 12, weight: selection == m ? .semibold : .medium))
                        .foregroundStyle(selection == m ? .primary : .secondary)
                        .padding(.horizontal, 11)
                        .frame(height: 22)
                        .background {
                            if selection == m {
                                Capsule().fill(.primary.opacity(0.13)).matchedGeometryEffect(id: "pill", in: pill)
                            }
                        }
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
            }
        }
        .padding(2)
        .background(.primary.opacity(0.05), in: Capsule())
    }
}

private struct SearchField: View {
    @Binding var text: String

    var body: some View {
        HStack(spacing: 5) {
            Image(systemName: "magnifyingglass").font(.system(size: 11)).foregroundStyle(.secondary)
            TextField("Search", text: $text)
                .textFieldStyle(.plain)
                .font(.system(size: 12))
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark.circle.fill").font(.system(size: 11)).foregroundStyle(.tertiary) }
                    .buttonStyle(.plain)
            }
        }
        .padding(.horizontal, 8)
        .frame(height: 24)
        .background(.primary.opacity(0.06), in: RoundedRectangle(cornerRadius: 7, style: .continuous))
    }
}

struct Sidebar: View {
    @Environment(Store.self) private var store
    @Environment(Nav.self) private var nav
    @State private var month: Date?
    @AppStorage("sidebarList") private var list = "upcoming"

    var body: some View {
        let cal = Calendar.current
        let shown = month ?? cal.dateInterval(of: .month, for: nav.anchor)!.start
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 2) {
                Spacer()
                ForEach(Pane.allCases) { p in
                    Button { nav.pane = p } label: {
                        Image(systemName: p.symbol)
                            .font(.system(size: 12, weight: nav.pane == p ? .semibold : .regular))
                            .foregroundStyle(nav.pane == p ? Color.accentColor : .secondary)
                            .frame(width: 26, height: 24)
                            .background(nav.pane == p ? Color.accentColor.opacity(0.14) : .clear, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .help(p == .agenda ? "Calendar" : p.title)
                }
            }
            .frame(height: 40)
            .padding(.top, 2)
            .padding(.trailing, 10)

            HStack(alignment: .firstTextBaseline, spacing: 0) {
                Text(shown.formatted(.dateTime.month(.wide)))
                    .font(.system(size: 24, weight: .bold))
                Text(" \(shown.formatted(.dateTime.year()))")
                    .font(.system(size: 24, weight: .regular))
                    .foregroundStyle(.red)
                Spacer(minLength: 4)
                Button { month = cal.date(byAdding: .month, value: -1, to: shown) } label: { Image(systemName: "chevron.left").frame(width: 20, height: 20) }
                Button { month = cal.date(byAdding: .month, value: 1, to: shown) } label: { Image(systemName: "chevron.right").frame(width: 20, height: 20) }
            }
            .buttonStyle(.plain)
            .font(.system(size: 12, weight: .semibold))
            .lineLimit(1)
            .minimumScaleFactor(0.7)
            .padding(.horizontal, 14)
            .padding(.top, 4)

            MiniMonth(month: shown)
                .padding(.horizontal, 10)
                .padding(.top, 10)

            Rectangle().fill(Theme.line).frame(height: 1).padding(.top, 10)
            Picker("", selection: $list) {
                Text("Upcoming").tag("upcoming")
                Text("Tasks").tag("tasks")
            }
            .pickerStyle(.segmented)
            .labelsHidden()
            .padding(.horizontal, 12)
            .padding(.top, 8)
            if list == "tasks" { SidebarTasks() } else { Upcoming() }
        }
        .onChange(of: nav.anchor) { month = nil }
    }
}

private struct MiniMonth: View {
    @Environment(Store.self) private var store
    @Environment(Nav.self) private var nav
    let month: Date

    var body: some View {
        let cal = Calendar.current
        let first = cal.dateInterval(of: .weekOfYear, for: month)!.start
        let days = (0..<42).map { cal.date(byAdding: .day, value: $0, to: first)! }
        let events = store.visible.filter { !$0.declined }
        let today = cal.startOfDay(for: store.now)
        let selectedWeek = nav.pane == .agenda && nav.mode == .week && nav.dayOffset == 0 ? nav.weekStart() : nil
        VStack(spacing: 1) {
            HStack(spacing: 0) {
                ForEach(0..<7, id: \.self) { i in
                    let d = days[i]
                    Text(d.formatted(.dateTime.weekday(.abbreviated)).uppercased())
                        .font(.system(size: 8.5, weight: .semibold))
                        .foregroundStyle(cal.component(.weekday, from: d) == cal.component(.weekday, from: today) ? Color.accentColor : .secondary)
                        .frame(maxWidth: .infinity)
                }
            }
            .padding(.bottom, 2)
            ForEach(0..<6, id: \.self) { row in
                let week = Array(days[row * 7..<row * 7 + 7])
                HStack(spacing: 0) {
                    ForEach(week, id: \.self) { d in
                        let isToday = d == today
                        let inMonth = cal.isDate(d, equalTo: month, toGranularity: .month)
                        let dayEvents = events.filter { $0.occurs(on: d) && !$0.allDay }
                        let colors = dots(dayEvents)
                        let selectedDay = nav.pane == .agenda && (nav.mode == .day && d == nav.anchor || nav.mode == .week && nav.dayOffset != 0 && d >= nav.gridStart && d < cal.date(byAdding: .day, value: 7, to: nav.gridStart)!)
                        Button { nav.show(d) } label: {
                            VStack(spacing: 2) {
                                Text("\(cal.component(.day, from: d))")
                                    .font(.system(size: 11, weight: isToday ? .bold : .medium))
                                    .monospacedDigit()
                                    .foregroundStyle(isToday ? Color.white : inMonth ? Color.primary : Color.secondary.opacity(0.6))
                                    .frame(width: 21, height: 21)
                                    .background {
                                        if isToday { Circle().fill(Color.accentColor) }
                                        else if selectedDay { Circle().fill(.primary.opacity(0.12)) }
                                    }
                                HStack(spacing: 2) {
                                    ForEach(Array(colors.enumerated()), id: \.offset) { _, c in
                                        Circle().fill(c).frame(width: 3.5, height: 3.5)
                                    }
                                }
                                .frame(height: 4)
                                .opacity(inMonth ? 1 : 0.5)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 1)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                    }
                }
                .background {
                    if let selectedWeek, week.first == selectedWeek {
                        RoundedRectangle(cornerRadius: 7, style: .continuous).fill(.primary.opacity(0.07))
                    }
                }
            }
        }
    }
}

private func dots(_ events: [Event]) -> [Color] {
    var out: [Color] = []
    for e in events.sorted(by: { $0.start < $1.start }) where !out.contains(e.color) {
        out.append(e.color)
        if out.count == 4 { break }
    }
    return out
}

private struct SidebarTasks: View {
    @Environment(Store.self) private var store

    var body: some View {
        let open = store.tasks.sorted { ($0.due ?? .distantFuture, $0.title) < ($1.due ?? .distantFuture, $1.title) }
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text("Drag a task onto the calendar").font(.system(size: 10.5)).foregroundStyle(.secondary)
                    Spacer()
                    Button { store.planTasks() } label: { Label("Plan", systemImage: "wand.and.stars") }
                        .buttonStyle(.borderless)
                        .font(.system(size: 11, weight: .semibold))
                        .help("Give every task with a length a slot before its due date")
                }
                if open.isEmpty {
                    Text("All clear").font(.system(size: 11)).foregroundStyle(.secondary)
                }
                ForEach(open) { t in
                    SidebarTask(task: t)
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
        }
        .scrollIndicators(.never)
    }
}

private struct SidebarTask: View {
    @Environment(Store.self) private var store
    let task: TaskItem

    var body: some View {
        let slot = store.slots(of: task).first
        HStack(alignment: .top, spacing: 7) {
            Circle().strokeBorder(task.color, lineWidth: 1.5).frame(width: 9, height: 9).padding(.top, 3)
            VStack(alignment: .leading, spacing: 1) {
                Text(task.title).font(.system(size: 11.5, weight: .medium)).lineLimit(2)
                let sub = [task.due.map { Fmt.dayTitle($0) }, slot.map { "planned \(Fmt.day.string(from: $0.start)) \(Fmt.time.string(from: $0.start))" }].compactMap { $0 }.joined(separator: " · ")
                if !sub.isEmpty { Text(sub).font(.system(size: 9.5)).foregroundStyle(slot != nil ? Color.accentColor : .secondary).lineLimit(1) }
            }
            Spacer(minLength: 0)
            LengthMenu(task: task, compact: true)
        }
        .padding(6)
        .background(.primary.opacity(0.04), in: RoundedRectangle(cornerRadius: 7, style: .continuous))
        .contentShape(Rectangle())
        .draggable("task:\(task.id)") { TaskChip(task: task) }
    }
}

private struct Upcoming: View {
    @Environment(Store.self) private var store

    var body: some View {
        let cal = Calendar.current
        let today = cal.startOfDay(for: store.now)
        let days = (0..<7).map { cal.date(byAdding: .day, value: $0, to: today)! }
        let events = store.visible
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(days, id: \.self) { d in
                    let items = events.filter { $0.occurs(on: d) }.sorted { ($0.allDay ? 0 : 1, $0.start) < ($1.allDay ? 0 : 1, $1.start) }
                    if !items.isEmpty || d == today {
                        UpcomingDay(day: d, items: items, now: store.now)
                    }
                }
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
        }
        .scrollIndicators(.never)
    }
}

private struct UpcomingDay: View {
    let day: Date
    let items: [Event]
    let now: Date
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let cal = Calendar.current
        let isToday = cal.isDateInToday(day)
        let label = isToday ? "TODAY" : cal.isDateInTomorrow(day) ? "TOMORROW" : day.formatted(.dateTime.weekday(.wide)).uppercased()
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 4) {
                Text(label).foregroundStyle(isToday ? Color.accentColor : .primary)
                Text(day.formatted(.dateTime.day(.twoDigits).month(.twoDigits).year())).foregroundStyle(isToday ? Color.accentColor.opacity(0.8) : .secondary)
            }
            .font(.system(size: 10.5, weight: .bold))
            let allDay = items.filter(\.allDay)
            if !allDay.isEmpty {
                FlowRow(spacing: 4) {
                    ForEach(allDay) { e in
                        Text(e.title)
                            .font(.system(size: 10, weight: .semibold))
                            .lineLimit(1)
                            .foregroundStyle(e.color.ink(scheme))
                            .padding(.horizontal, 6)
                            .padding(.vertical, 2)
                            .background(e.color.deep(scheme, lift: true), in: RoundedRectangle(cornerRadius: 4, style: .continuous))
                    }
                }
            }
            if items.isEmpty {
                Text("Nothing planned").font(.system(size: 11)).foregroundStyle(.secondary)
            }
            ForEach(items.filter { !$0.allDay }) { e in
                UpcomingRow(event: e, day: day, past: e.end <= now)
            }
        }
        .padding(.bottom, 14)
    }
}

private struct UpcomingRow: View {
    let event: Event
    let day: Date
    let past: Bool
    @State private var detail = false

    var body: some View {
        let cal = Calendar.current
        let start = cal.startOfDay(for: day)
        let end = cal.date(byAdding: .day, value: 1, to: start)!
        let time = event.start < start ? "ends at \(Fmt.time.string(from: event.end))"
            : event.end > end ? "starts at \(Fmt.time.string(from: event.start))"
            : "\(Fmt.time.string(from: event.start)) – \(Fmt.time.string(from: event.end))"
        HStack(alignment: .top, spacing: 7) {
            Group {
                if event.reply == .pending || event.reply == .tentative {
                    Circle().strokeBorder(event.color, lineWidth: 1.5)
                } else {
                    Circle().fill(event.color)
                }
            }
            .frame(width: 8, height: 8)
            .padding(.top, 3)
            VStack(alignment: .leading, spacing: 1) {
                Text(time).font(.system(size: 10)).monospacedDigit().foregroundStyle(.secondary)
                Text(event.title)
                    .font(.system(size: 11.5, weight: .medium))
                    .strikethrough(event.declined)
                    .lineLimit(2)
                if let loc = event.location, !loc.isEmpty {
                    Text(loc).font(.system(size: 9.5)).foregroundStyle(.tertiary).lineLimit(2)
                }
            }
            Spacer(minLength: 0)
        }
        .opacity(past || event.declined ? 0.45 : 1)
        .contentShape(Rectangle())
        .onTapGesture { detail = true }
        .popover(isPresented: $detail, arrowEdge: .trailing) { EventDetail(event: event, dismiss: { detail = false }) }
    }
}

private struct FlowRow: Layout {
    var spacing: CGFloat = 4

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 200
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0 && x + size.width > width { x = 0; y += line + spacing; line = 0 }
            x += min(size.width, width) + spacing
            line = max(line, size.height)
        }
        return CGSize(width: width, height: y + line)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(ProposedViewSize(width: bounds.width, height: nil))
            if x > 0 && x + size.width > bounds.width { x = 0; y += line + spacing; line = 0 }
            s.place(at: CGPoint(x: bounds.minX + x, y: bounds.minY + y), proposal: ProposedViewSize(width: min(size.width, bounds.width), height: size.height))
            x += min(size.width, bounds.width) + spacing
            line = max(line, size.height)
        }
    }
}

struct NextCard: View {
    @Environment(Store.self) private var store
    @State private var hover = false

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { ctx in
            let now = ctx.date
            let events = store.visible
            let current = Blocks.current(events, at: now)
            let next = Blocks.next(events, after: now)
            if let e = current ?? next {
                let isNow = current != nil
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 5) {
                        Circle().fill(e.color).frame(width: 6, height: 6)
                        Text("\(isNow ? "Now" : "Next"): \(e.title)").lineLimit(1)
                    }
                    .font(.system(size: 11, weight: .semibold))
                    HStack(alignment: .firstTextBaseline, spacing: 6) {
                        Text(Fmt.countdown((isNow ? e.end : e.start).timeIntervalSince(now)))
                            .font(.system(size: 26, weight: .semibold, design: .rounded))
                            .monospacedDigit()
                        Text(isNow ? "left, until \(Fmt.time.string(from: e.end))" : "free until \(Fmt.time.string(from: e.start))")
                            .font(.system(size: 10.5))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                    if isNow, let n = next {
                        Text("then \(n.title) at \(Fmt.time.string(from: n.start))")
                            .font(.system(size: 10))
                            .foregroundStyle(.secondary)
                            .lineLimit(1)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 9)
                .frame(width: 220, alignment: .leading)
                .background(Theme.card, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                .overlay(RoundedRectangle(cornerRadius: 11, style: .continuous).strokeBorder(Theme.line))
                .shadow(color: .black.opacity(0.25), radius: 14, y: 6)
                .opacity(hover ? 0.12 : 1)
                .animation(.easeOut(duration: 0.15), value: hover)
                .onHover { hover = $0 }
            }
        }
    }
}

struct MonthGrid: View {
    @Environment(Store.self) private var store
    @Environment(Nav.self) private var nav
    @State private var swipe: CGFloat = 0
    @State private var swiped = false

    var body: some View {
        let cal = Calendar.current
        let monthStart = cal.dateInterval(of: .month, for: nav.anchor)!.start
        let first = nav.weekStart(monthStart)
        let days = (0..<42).map { cal.date(byAdding: .day, value: $0, to: first)! }
        let events = store.visible
        VStack(spacing: 0) {
            HStack(spacing: 0) {
                ForEach(0..<7, id: \.self) { i in
                    Text(days[i].formatted(.dateTime.weekday(.abbreviated)).uppercased())
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.leading, 8)
                }
            }
            .padding(.vertical, 6)
            Rectangle().fill(Theme.line).frame(height: 1)
            GeometryReader { geo in
                let rowHeight = geo.size.height / 6
                VStack(spacing: 0) {
                    ForEach(0..<6, id: \.self) { row in
                        HStack(spacing: 0) {
                            ForEach(days[row * 7..<row * 7 + 7], id: \.self) { d in
                                MonthCell(day: d, inMonth: cal.isDate(d, equalTo: monthStart, toGranularity: .month), events: events.filter { $0.occurs(on: d) }, height: rowHeight, now: store.now)
                                    .onTapGesture(count: 2) { nav.show(d, mode: .day) }
                                Rectangle().fill(Theme.line).frame(width: 1)
                            }
                        }
                        .frame(height: rowHeight)
                        Rectangle().fill(Theme.line).frame(height: 1)
                    }
                }
                .background(SwipeCatcher(onDelta: { dx in
                    guard !swiped else { return }
                    swipe += dx
                    if abs(swipe) > geo.size.width / 4 {
                        swiped = true
                        withAnimation(.snappy(duration: 0.25)) { nav.scroll(swipe > 0 ? -1 : 1) }
                    }
                }, onEnd: { swipe = 0; swiped = false }))
            }
        }
    }
}

private struct MonthCell: View {
    let day: Date
    let inMonth: Bool
    let events: [Event]
    let height: CGFloat
    let now: Date
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let cal = Calendar.current
        let isToday = cal.isDateInToday(day)
        let sorted = events.sorted { ($0.allDay ? 0 : 1, $0.start) < ($1.allDay ? 0 : 1, $1.start) }
        let room = max(0, Int((height - 30) / 15))
        let fits = sorted.count <= room ? sorted.count : max(0, room - 1)
        VStack(alignment: .leading, spacing: 2) {
            HStack {
                Text("\(cal.component(.day, from: day))")
                    .font(.system(size: 12, weight: isToday ? .bold : .medium))
                    .monospacedDigit()
                    .foregroundStyle(isToday ? Color.white : inMonth ? .primary : .secondary)
                    .frame(minWidth: 22, minHeight: 22)
                    .background(isToday ? Color.accentColor : .clear, in: Circle())
                Spacer()
            }
            ForEach(sorted.prefix(fits)) { e in
                if e.allDay {
                    Text(e.title)
                        .font(.system(size: 10, weight: .semibold))
                        .lineLimit(1)
                        .padding(.horizontal, 4)
                        .frame(maxWidth: .infinity, minHeight: 13, alignment: .leading)
                        .foregroundStyle(e.color.ink(scheme))
                        .background(e.color.deep(scheme), in: RoundedRectangle(cornerRadius: 3))
                } else {
                    HStack(spacing: 4) {
                        Circle().fill(e.color).frame(width: 5, height: 5)
                        Text(Fmt.time.string(from: e.start)).foregroundStyle(.secondary).monospacedDigit()
                        Text(e.title).lineLimit(1)
                    }
                    .font(.system(size: 10))
                    .frame(height: 13)
                    .opacity(e.end <= now || e.declined ? 0.5 : 1)
                }
            }
            if sorted.count > fits {
                Text("+\(sorted.count - fits) more").font(.system(size: 9.5, weight: .medium)).foregroundStyle(.secondary).padding(.leading, 2)
            }
            Spacer(minLength: 0)
        }
        .padding(4)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(isToday ? Theme.today : .clear)
        .opacity(inMonth ? 1 : 0.55)
        .contentShape(Rectangle())
    }
}

struct SwipeCatcher: NSViewRepresentable {
    var onDelta: (CGFloat) -> Void
    var onEnd: () -> Void

    func makeNSView(context: Context) -> Catcher {
        let v = Catcher()
        v.onDelta = onDelta
        v.onEnd = onEnd
        return v
    }

    func updateNSView(_ v: Catcher, context: Context) {
        v.onDelta = onDelta
        v.onEnd = onEnd
    }

    final class Catcher: NSView {
        var onDelta: (CGFloat) -> Void = { _ in }
        var onEnd: () -> Void = {}
        private var monitor: Any?
        private enum Lock { case none, horizontal, vertical }
        private var lock = Lock.none
        private var settle: DispatchWorkItem?

        override func hitTest(_ point: NSPoint) -> NSView? { nil }

        override func viewDidMoveToWindow() {
            if let monitor { NSEvent.removeMonitor(monitor) }
            monitor = nil
            guard window != nil else { return }
            monitor = NSEvent.addLocalMonitorForEvents(matching: .scrollWheel) { [weak self] e in
                guard let self else { return e }
                return self.handle(e) ? nil : e
            }
        }

        private func handle(_ e: NSEvent) -> Bool {
            let precise = e.hasPreciseScrollingDeltas
            let starting = e.phase == .began || e.phase == .mayBegin || (!precise && lock == .none)
            if starting {
                guard e.window === window, bounds.contains(convert(e.locationInWindow, from: nil)) else { return false }
                if e.phase == .mayBegin { return false }
            }
            if lock == .none {
                guard e.window === window, bounds.contains(convert(e.locationInWindow, from: nil)) else { return false }
                if e.scrollingDeltaX == 0 && e.scrollingDeltaY == 0 { return false }
                lock = abs(e.scrollingDeltaX) > abs(e.scrollingDeltaY) ? .horizontal : .vertical
            }
            let ended = e.momentumPhase == .ended || e.momentumPhase == .cancelled
            if lock == .vertical {
                if e.phase == .ended || e.phase == .cancelled || ended || !precise { lock = .none }
                return false
            }
            settle?.cancel()
            if e.momentumPhase == .began || e.momentumPhase == .changed || e.phase == .changed || e.phase == .began || !precise {
                onDelta(precise ? e.scrollingDeltaX : e.scrollingDeltaX * 12)
            }
            if ended {
                finish()
            } else if e.phase == .ended || e.phase == .cancelled || !precise {
                let work = DispatchWorkItem { [weak self] in self?.finish() }
                settle = work
                DispatchQueue.main.asyncAfter(deadline: .now() + (precise ? 0.08 : 0.2), execute: work)
            }
            return true
        }

        private func finish() {
            settle?.cancel()
            settle = nil
            lock = .none
            onEnd()
        }

        deinit {
            if let monitor { NSEvent.removeMonitor(monitor) }
        }
    }
}

struct SearchResults: View {
    @Environment(Store.self) private var store
    let query: String

    var body: some View {
        let q = query.trimmingCharacters(in: .whitespaces)
        let hits = store.visible.filter { e in
            [e.title, e.location ?? "", e.notes ?? "", e.calendarTitle].contains { $0.localizedCaseInsensitiveContains(q) }
        }.sorted { $0.start < $1.start }
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 6) {
                Text(hits.isEmpty ? "Nothing matches “\(q)”" : "\(hits.count) match\(hits.count == 1 ? "" : "es")")
                    .font(.headline)
                    .padding(.bottom, 4)
                ForEach(hits) { EventRow(event: $0, showDay: true, now: store.now) }
            }
            .padding(24)
            .frame(maxWidth: 760, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
    }
}
