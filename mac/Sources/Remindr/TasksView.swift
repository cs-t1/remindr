import SwiftUI

private enum Group: Int, CaseIterable {
    case overdue, today, tomorrow, week, later, none

    var title: String {
        switch self {
        case .overdue: "Overdue"
        case .today: "Today"
        case .tomorrow: "Tomorrow"
        case .week: "Next 7 days"
        case .later: "Later"
        case .none: "No date"
        }
    }

    static func of(_ t: TaskItem, _ cal: Calendar = .current) -> Group {
        guard let due = t.due else { return .none }
        let today = cal.startOfDay(for: Date())
        let day = cal.startOfDay(for: due)
        if day < today { return .overdue }
        if day == today { return .today }
        if cal.isDateInTomorrow(due) { return .tomorrow }
        if day < cal.date(byAdding: .day, value: 8, to: today)! { return .week }
        return .later
    }
}

struct TasksView: View {
    @Environment(Store.self) private var store
    @State private var list: String?
    @State private var newTitle = ""

    var body: some View {
        let shown = store.tasks.filter { list == nil || $0.listId == list }
        let groups = Dictionary(grouping: shown) { Group.of($0) }
        let present = Group.allCases.filter { !(groups[$0] ?? []).isEmpty }
        GeometryReader { geo in
            let cols = max(1, min(present.count, Int((geo.size.width - 48) / 320)))
            ScrollView {
                VStack(alignment: .leading, spacing: 14) {
                    if store.reminderAccess == .denied {
                        Card {
                            Text("remindr can't see your reminders").font(.headline)
                            Text("Allow it in System Settings › Privacy & Security › Reminders. Your Nextcloud task lists show up once your Nextcloud account has Reminders turned on under Internet Accounts.").font(.callout)
                            HStack {
                                Button("Open Privacy Settings") { NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Reminders")!) }
                                Button("Internet Accounts") { NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.Internet-Accounts-Settings.extension")!) }
                            }
                        }
                        .frame(maxWidth: 640, alignment: .leading)
                    } else {
                        HStack(spacing: 10) {
                            Button { store.planTasks() } label: { Label("Plan my tasks", systemImage: "wand.and.stars") }
                                .buttonStyle(.borderedProminent)
                            Text("Tasks with a length get a slot before their due date, and move again each morning if they slip. Drag a slot to keep it where you put it.")
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                        .frame(maxWidth: 640, alignment: .leading)
                        HStack {
                            TextField("New task", text: $newTitle)
                                .textFieldStyle(.roundedBorder)
                                .onSubmit(add)
                            Button("Add", action: add).disabled(newTitle.trimmingCharacters(in: .whitespaces).isEmpty)
                            if store.lists.count > 1 {
                                Picker("", selection: $list) {
                                    Text("All lists").tag(String?.none)
                                    ForEach(store.lists, id: \.calendarIdentifier) { l in Text(l.title).tag(String?.some(l.calendarIdentifier)) }
                                }
                                .labelsHidden()
                                .fixedSize()
                            }
                        }
                        .frame(maxWidth: 640, alignment: .leading)
                        if shown.isEmpty {
                            Text("All clear").font(.title3.weight(.semibold)).padding(.top, 24)
                            Text("Nothing open in \(list == nil ? "your lists" : "this list").").foregroundStyle(.secondary)
                        }
                        HStack(alignment: .top, spacing: 14) {
                            ForEach(Array(Self.columns(present, groups.mapValues(\.count), cols).enumerated()), id: \.offset) { _, col in
                                VStack(alignment: .leading, spacing: 14) {
                                    ForEach(col, id: \.self) { g in
                                        let items = groups[g] ?? []
                                        VStack(alignment: .leading, spacing: 6) {
                                            SectionHeader(title: g.title, detail: "\(items.count)")
                                            ForEach(items.sorted { ($0.due ?? .distantFuture, $0.title) < ($1.due ?? .distantFuture, $1.title) }) { t in
                                                TaskRow(task: t, overdue: g == .overdue, showList: list == nil && store.lists.count > 1)
                                            }
                                        }
                                        .padding(cols > 1 ? 12 : 0)
                                        .background(cols > 1 ? Theme.sidebar : .clear, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
                                    }
                                }
                                .frame(maxWidth: .infinity, alignment: .topLeading)
                            }
                        }
                    }
                }
                .padding(24)
                .frame(maxWidth: cols == 1 ? 760 : .infinity, alignment: .leading)
                .frame(maxWidth: .infinity)
            }
        }
    }

    private static func columns(_ groups: [Group], _ counts: [Group: Int], _ n: Int) -> [[Group]] {
        guard n > 1 else { return [groups] }
        let weight = { (g: Group) in (counts[g] ?? 0) + 2 }
        let total = groups.map(weight).reduce(0, +)
        var out: [[Group]] = [[]]
        var sum = 0
        for (i, g) in groups.enumerated() {
            let left = groups.count - i
            let open = n - out.count
            if !out[out.count - 1].isEmpty && open > 0 && (sum + weight(g) / 2 > total * out.count / n || left <= open) {
                out.append([])
            }
            out[out.count - 1].append(g)
            sum += weight(g)
        }
        return out
    }

    private func add() {
        let title = newTitle.trimmingCharacters(in: .whitespaces)
        guard !title.isEmpty else { return }
        store.addTask(title: title, listId: list, due: nil)
        newTitle = ""
    }
}

struct LengthMenu: View {
    @Environment(Store.self) private var store
    let task: TaskItem
    var compact = false

    var body: some View {
        Menu {
            ForEach([15, 30, 45, 60, 90, 120], id: \.self) { m in
                Button(Fmt.duration(TimeInterval(m * 60))) { store.setLength(task, m) }
            }
            if task.length != nil {
                Divider()
                Button("No length") { store.setLength(task, nil) }
            }
        } label: {
            Label(task.length.map { Fmt.duration(TimeInterval($0 * 60)) } ?? (compact ? "" : "Length"), systemImage: "timer")
                .font(.caption.weight(.medium))
                .foregroundStyle(task.length == nil ? Color.secondary : Color.primary)
        }
        .menuStyle(.borderlessButton)
        .menuIndicator(.hidden)
        .fixedSize()
        .help("How long it takes. Tasks with a length get planned into your calendar.")
    }
}

struct TaskChip: View {
    let task: TaskItem

    var body: some View {
        HStack(spacing: 6) {
            Rectangle().fill(task.color).frame(width: 3)
            Text(task.title).font(.system(size: 11, weight: .semibold)).lineLimit(1)
            if let l = task.length { Text(Fmt.duration(TimeInterval(l * 60))).font(.system(size: 10)).foregroundStyle(.secondary) }
        }
        .padding(.trailing, 8)
        .frame(height: 24)
        .background(task.color.opacity(0.25), in: RoundedRectangle(cornerRadius: 4))
    }
}

struct TaskRow: View {
    @Environment(Store.self) private var store
    let task: TaskItem
    var overdue = false
    var showList = false
    @State private var done = false
    @State private var menu = false
    @State private var picking = false
    @State private var picked = Date()

    var body: some View {
        HStack(spacing: 12) {
            Button {
                done = true
                store.complete(task)
            } label: {
                Image(systemName: done ? "checkmark.circle.fill" : "circle").font(.title3).foregroundStyle(done ? Color.accentColor : .secondary)
            }
            .buttonStyle(.plain)
            VStack(alignment: .leading, spacing: 2) {
                Text(task.title).font(.body.weight(.medium)).lineLimit(2)
                let sub = [task.due.map(label), task.recurring ? "Repeats" : nil, showList ? task.listTitle : nil].compactMap { $0 }.joined(separator: " · ")
                if !sub.isEmpty { Text(sub).font(.subheadline).foregroundStyle(overdue ? .red : .secondary) }
                if let slot = store.slots(of: task).first {
                    Label("Planned \(Fmt.dayTitle(slot.start).lowercased()) \(Fmt.time.string(from: slot.start))", systemImage: slot.task?.auto == true ? "wand.and.stars" : "calendar")
                        .font(.caption.weight(.medium))
                        .foregroundStyle(Color.accentColor)
                }
            }
            Spacer()
            LengthMenu(task: task)
            Circle().fill(task.color).frame(width: 8, height: 8)
            Menu {
                schedule
            } label: {
                Image(systemName: "calendar.badge.clock")
            }
            .menuStyle(.borderlessButton)
            .menuIndicator(.hidden)
            .fixedSize()
            .help("Schedule")
        }
        .padding(.vertical, 8)
        .padding(.horizontal, 12)
        .background(.background.secondary, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .contextMenu { schedule }
        .draggable("task:\(task.id)") { TaskChip(task: task) }
        .popover(isPresented: $picking) {
            VStack {
                DatePicker("Due", selection: $picked).datePickerStyle(.graphical).labelsHidden()
                HStack {
                    Button("All day") { picking = false; store.schedule(task, picked, withTime: false) }
                    Spacer()
                    Button("Set time") { picking = false; store.schedule(task, picked, withTime: true) }.keyboardShortcut(.defaultAction)
                }
            }
            .padding(14)
            .frame(width: 300)
        }
    }

    @ViewBuilder private var schedule: some View {
        let cal = Calendar.current
        let now = Date()
        let today = cal.startOfDay(for: now)
        Button("Mark done") { store.complete(task) }
        Divider()
        Button("Today") { store.schedule(task, today, withTime: false) }
        if cal.component(.hour, from: now) < 17 {
            Button("This evening (18:00)") { store.schedule(task, cal.date(bySettingHour: 18, minute: 0, second: 0, of: today)!, withTime: true) }
        } else {
            let later = cal.date(bySetting: .minute, value: 0, of: now.addingTimeInterval(5400))!
            Button("Later today (\(Fmt.time.string(from: later)))") { store.schedule(task, later, withTime: true) }
        }
        Button("Tomorrow") { store.schedule(task, cal.date(byAdding: .day, value: 1, to: today)!, withTime: false) }
        let weekday = cal.component(.weekday, from: today)
        if (2...5).contains(weekday) {
            let saturday = cal.nextDate(after: today, matching: DateComponents(weekday: 7), matchingPolicy: .nextTime)!
            Button("This weekend (\(Fmt.day.string(from: saturday)))") { store.schedule(task, saturday, withTime: false) }
        }
        let monday = cal.nextDate(after: today, matching: DateComponents(weekday: 2), matchingPolicy: .nextTime)!
        Button("Next week (\(Fmt.day.string(from: monday)))") { store.schedule(task, monday, withTime: false) }
        Button("Pick a date and time…") {
            picked = task.due ?? cal.date(bySettingHour: 9, minute: 0, second: 0, of: today)!
            picking = true
        }
        if task.due != nil {
            Divider()
            Button("Remove date") { store.schedule(task, nil, withTime: false) }
        }
    }

    private func label(_ d: Date) -> String {
        let day = Fmt.dayTitle(d)
        return task.hasTime ? "\(day) \(Fmt.time.string(from: d))" : day
    }
}
