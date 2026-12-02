import AppKit
import EventKit
import RemindrCore
import SwiftUI
import UserNotifications

@Observable
@MainActor
final class Store {
    enum Access { case unknown, granted, denied }

    let ek = EKEventStore()
    let sample: Bool
    var prefs = Prefs.load() {
        didSet {
            prefs.save()
            if oldValue.hiddenCalendars != prefs.hiddenCalendars || oldValue.leadMinutes != prefs.leadMinutes { reload() }
            if oldValue.hermesURL != prefs.hermesURL || oldValue.hermesConversation != prefs.hermesConversation { hermes = nil }
        }
    }
    var calendarAccess = Access.unknown
    var reminderAccess = Access.unknown
    var calendars: [EKCalendar] = []
    var lists: [EKCalendar] = []
    var events: [Event] = []
    var tasks: [TaskItem] = []
    var now = Date()
    var toast: String?
    var toastUndo: (() -> Void)?
    var focus: FocusTimer? {
        didSet { scheduleFocusEnd() }
    }

    var results: [PlanResult] = []
    var thinking = false
    var runStatus: String?
    var control: RunControl?

    private var ekEvents: [String: EKEvent] = [:]
    private var ekReminders: [String: EKReminder] = [:]
    private var planIds: [Int: String] = [:]
    private var planTodos: [Int: TaskItem] = [:]
    private var hermes: HermesClient?
    private var observer: NSObjectProtocol?
    private var ticker: Timer?

    init(sample: Bool = false) {
        self.sample = sample
        if sample { loadSample() }
    }

    var visible: [Event] { events.filter { !prefs.hiddenCalendars.contains($0.calendarId) } }
    var writableCalendars: [EKCalendar] { calendars.filter(\.allowsContentModifications) }
    var hermesKey: String {
        get { Keychain.get("hermes") ?? "" }
        set {
            Keychain.set("hermes", newValue)
            hermes = nil
        }
    }

    func start() async {
        guard !sample else { return }
        ticker = Timer.scheduledTimer(withTimeInterval: 30, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.now = Date() }
        }
        observer = NotificationCenter.default.addObserver(forName: .EKEventStoreChanged, object: ek, queue: .main) { [weak self] _ in
            Task { @MainActor in self?.reload() }
        }
        await requestAccess()
        if Bundle.main.bundleIdentifier != nil {
            _ = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
        }
        reload()
    }

    func requestAccess() async {
        let ev = EKEventStore.authorizationStatus(for: .event)
        if ev == .notDetermined {
            calendarAccess = ((try? await ek.requestFullAccessToEvents()) ?? false) ? .granted : .denied
        } else {
            calendarAccess = ev == .fullAccess ? .granted : .denied
        }
        let rem = EKEventStore.authorizationStatus(for: .reminder)
        if rem == .notDetermined {
            reminderAccess = ((try? await ek.requestFullAccessToReminders()) ?? false) ? .granted : .denied
        } else {
            reminderAccess = rem == .fullAccess ? .granted : .denied
        }
    }

    var refreshing = false

    func refresh() {
        guard !refreshing else { return }
        refreshing = true
        if !sample { ek.refreshSourcesIfNecessary() }
        reload()
        Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 1_200_000_000)
            self?.reload()
            self?.refreshing = false
        }
    }

    func reload() {
        guard !sample else { return }
        now = Date()
        let cal = Calendar.current
        if calendarAccess == .granted {
            calendars = ek.calendars(for: .event).sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
            let from = cal.date(byAdding: .day, value: -7, to: cal.startOfDay(for: now))!
            let to = cal.date(byAdding: .day, value: 62, to: cal.startOfDay(for: now))!
            let found = ek.events(matching: ek.predicateForEvents(withStart: from, end: to, calendars: nil))
            var map: [String: EKEvent] = [:]
            events = found.map { e in
                let item = Self.event(e)
                map[item.id] = e
                return item
            }.sorted { $0.start < $1.start }
            ekEvents = map
        }
        if reminderAccess == .granted {
            lists = ek.calendars(for: .reminder).sorted { $0.title.localizedCaseInsensitiveCompare($1.title) == .orderedAscending }
            let predicate = ek.predicateForIncompleteReminders(withDueDateStarting: nil, ending: nil, calendars: nil)
            ek.fetchReminders(matching: predicate) { [weak self] found in
                let pairs = (found ?? []).map { (Self.task($0), $0) }
                Task { @MainActor in
                    guard let self else { return }
                    self.tasks = pairs.map(\.0)
                    self.ekReminders = Dictionary(pairs.map { ($0.0.id, $0.1) }, uniquingKeysWith: { a, _ in a })
                    self.autoPlanIfNeeded()
                }
            }
        }
        scheduleHeadsUps()
    }

    private static func event(_ e: EKEvent) -> Event {
        let me = e.attendees?.first(where: \.isCurrentUser)
        let organizedByMe = e.organizer?.isCurrentUser ?? true
        let reply: Event.Reply? = {
            guard let me, !organizedByMe else { return nil }
            switch me.participantStatus {
            case .accepted: return .accepted
            case .tentative: return .tentative
            case .declined: return .declined
            default: return .pending
            }
        }()
        let notes = e.notes
        return Event(
            id: "\(e.eventIdentifier ?? e.calendarItemIdentifier)@\(Int(e.startDate.timeIntervalSince1970))",
            ekId: e.eventIdentifier ?? e.calendarItemIdentifier,
            title: (e.title ?? "").isEmpty ? "(No title)" : e.title!,
            start: e.startDate,
            end: e.endDate,
            allDay: e.isAllDay,
            location: (e.location ?? "").isEmpty ? nil : e.location,
            notes: MeetLink.stripInvite(notes.map { TaskMarker.write(GroupMarker.write(FlexMarker.write(EnergyMarker.write($0, nil), nil), nil), nil) }).flatMap { $0.isEmpty ? nil : $0 },
            color: Self.ownColor(e) ?? Color(cg: e.calendar?.cgColor),
            calendarId: e.calendar?.calendarIdentifier ?? "",
            calendarTitle: e.calendar?.title ?? "",
            writable: e.calendar?.allowsContentModifications ?? false,
            recurring: e.hasRecurrenceRules,
            energy: EnergyMarker.read(notes),
            meet: MeetLink.find(e.location, notes, e.url?.absoluteString, e.title),
            reply: reply,
            rawNotes: notes,
            guests: e.attendees?.contains { !$0.isCurrentUser } ?? false
        )
    }

    private static func ownColor(_ e: EKEvent) -> Color? {
        let key = NSSelectorFromString("color")
        guard e.responds(to: key), let value = e.value(forKey: "color") else { return nil }
        if let c = value as? NSColor { return Color(nsColor: c) }
        if let s = value as? String { return hex(s) }
        if CFGetTypeID(value as CFTypeRef) == CGColor.typeID { return Color(cgColor: value as! CGColor) }
        return nil
    }

    private static func hex(_ s: String) -> Color? {
        let h = s.trimmingCharacters(in: CharacterSet(charactersIn: "# ")).prefix(6)
        guard h.count == 6, let v = UInt32(h, radix: 16) else { return nil }
        return Color(red: Double(v >> 16 & 0xFF) / 255, green: Double(v >> 8 & 0xFF) / 255, blue: Double(v & 0xFF) / 255)
    }

    private static func task(_ r: EKReminder) -> TaskItem {
        let comps = r.dueDateComponents
        let due = comps.flatMap { Calendar.current.date(from: $0) }
        return TaskItem(
            id: r.calendarItemIdentifier,
            title: (r.title ?? "").isEmpty ? "(No title)" : r.title!,
            notes: LengthMarker.write(r.notes, nil).isEmpty ? nil : LengthMarker.write(r.notes, nil),
            due: due,
            hasTime: comps?.hour != nil,
            listId: r.calendar?.calendarIdentifier ?? "",
            listTitle: r.calendar?.title ?? "",
            color: Color(cg: r.calendar?.cgColor),
            priority: r.priority,
            recurring: r.hasRecurrenceRules,
            uid: r.calendarItemExternalIdentifier ?? r.calendarItemIdentifier,
            length: LengthMarker.read(r.notes)
        )
    }

    // MARK: Quick add

    func parse(_ text: String) -> ParsedEntry? {
        let t = text.trimmingCharacters(in: .whitespaces)
        return t.isEmpty ? nil : QuickParser(dayFirst: prefs.dayFirst).parse(t, now: Date())
    }

    func calendarFor(tags: [String]) -> EKCalendar? {
        let writable = writableCalendars
        for tag in tags {
            if let c = writable.first(where: { $0.title.caseInsensitiveCompare(tag) == .orderedSame }) ?? writable.first(where: { $0.title.localizedCaseInsensitiveContains(tag) }) {
                return c
            }
        }
        if let id = prefs.defaultCalendar, let c = writable.first(where: { $0.calendarIdentifier == id }) { return c }
        return ek.defaultCalendarForNewEvents.flatMap { $0.allowsContentModifications ? $0 : nil } ?? writable.first
    }

    func defaultList() -> EKCalendar? {
        if let id = prefs.defaultList, let c = lists.first(where: { $0.calendarIdentifier == id }) { return c }
        return ek.defaultCalendarForNewReminders() ?? lists.first(where: \.allowsContentModifications)
    }

    @discardableResult
    func add(_ text: String) -> Bool {
        guard let p = parse(text) else { return false }
        if sample {
            toast = "Added \(p.title)"
            return true
        }
        do {
            switch p.kind {
            case .event:
                guard let start = p.start, let cal = calendarFor(tags: p.tags) else { return addTask(p) }
                let e = EKEvent(eventStore: ek)
                e.title = p.title
                e.startDate = start
                e.endDate = p.end ?? start.addingTimeInterval(3600)
                e.isAllDay = p.allDay
                e.location = p.location
                let notes = EnergyMarker.write(nil, p.energy)
                e.notes = notes.isEmpty ? nil : notes
                e.calendar = cal
                if let rule = Self.rule(p.repeatRule) { e.addRecurrenceRule(rule) }
                try ek.save(e, span: .thisEvent)
                toast = "Added \(p.title) to \(cal.title)"
            case .reminder, .note:
                return addTask(p)
            }
            reload()
            return true
        } catch {
            toast = "Couldn't add it: \(error.localizedDescription)"
            return false
        }
    }

    private func addTask(_ p: ParsedEntry) -> Bool {
        guard reminderAccess == .granted, let list = defaultList() else {
            toast = "Allow remindr to use Reminders to add to-dos"
            return false
        }
        let r = EKReminder(eventStore: ek)
        r.title = p.title
        r.calendar = list
        if let start = p.start {
            r.dueDateComponents = Self.components(start, withTime: !p.allDay)
            if !p.allDay { r.addAlarm(EKAlarm(absoluteDate: start)) }
        }
        do {
            try ek.save(r, commit: true)
            toast = "Added \(p.title) to \(list.title)"
            reload()
            return true
        } catch {
            toast = "Couldn't add it: \(error.localizedDescription)"
            return false
        }
    }

    private static func rule(_ r: Repeat) -> EKRecurrenceRule? {
        switch r {
        case .none: return nil
        case .daily: return EKRecurrenceRule(recurrenceWith: .daily, interval: 1, end: nil)
        case .weekdays:
            let days = [EKWeekday.monday, .tuesday, .wednesday, .thursday, .friday].map { EKRecurrenceDayOfWeek($0) }
            return EKRecurrenceRule(recurrenceWith: .weekly, interval: 1, daysOfTheWeek: days, daysOfTheMonth: nil, monthsOfTheYear: nil, weeksOfTheYear: nil, daysOfTheYear: nil, setPositions: nil, end: nil)
        case .weekly: return EKRecurrenceRule(recurrenceWith: .weekly, interval: 1, end: nil)
        case .monthly: return EKRecurrenceRule(recurrenceWith: .monthly, interval: 1, end: nil)
        case .yearly: return EKRecurrenceRule(recurrenceWith: .yearly, interval: 1, end: nil)
        }
    }

    private static func components(_ d: Date, withTime: Bool) -> DateComponents {
        var c = Calendar.current.dateComponents(withTime ? [.year, .month, .day, .hour, .minute] : [.year, .month, .day], from: d)
        c.calendar = Calendar.current
        c.timeZone = withTime ? TimeZone.current : nil
        return c
    }

    // MARK: Events

    func delete(_ e: Event, future: Bool = false) {
        guard let ekEvent = ekEvents[e.id] else { return }
        do {
            try ek.remove(ekEvent, span: future ? .futureEvents : .thisEvent)
            toast = "Deleted \(e.title)"
            reload()
        } catch {
            toast = "Couldn't delete it: \(error.localizedDescription)"
        }
    }

    // MARK: Rearranging

    private struct RuleKey: Hashable {
        let id: String
        let title: String
        let notes: String?
        let start: Date
        let end: Date
        let started: Bool
        let ended: Bool
    }

    @ObservationIgnored private var ruleCache: [RuleKey: FlexRule] = [:]

    func rule(_ e: Event) -> FlexRule {
        let key = RuleKey(id: e.id, title: e.title, notes: e.rawNotes, start: e.start, end: e.end, started: e.start <= now, ended: e.end <= now)
        if let r = ruleCache[key] { return r }
        let r = FlexRules.classify(
            title: e.title, description: e.rawNotes, start: e.start, end: e.end, now: now,
            recurring: e.recurring, withPeople: e.guests || e.reply != nil, call: e.meet != nil, readOnly: !e.writable, overnight: true
        )
        if ruleCache.count > 4000 { ruleCache.removeAll() }
        ruleCache[key] = r
        return r
    }

    func reflow(_ moves: [(Event, Date, Date)]) {
        guard let main = moves.first else { return }
        let resized = main.2.timeIntervalSince(main.1) != main.0.end.timeIntervalSince(main.0.start)
        let text = (resized ? "\(main.0.title) now \(Fmt.time.string(from: main.1))–\(Fmt.time.string(from: main.2))" : "\(main.0.title) moved to \(Fmt.time.string(from: main.1))")
            + (moves.count > 1 ? " · \(moves.count - 1) more shifted" : "")
        if sample {
            let before = events
            for (e, s, end) in moves {
                guard let i = events.firstIndex(where: { $0.id == e.id }) else { continue }
                events[i] = e.moved(s, end)
                if let tag = e.task, tag.auto { events[i].rawNotes = TaskMarker.write(e.rawNotes, TaskTag(uid: tag.uid, auto: false)) }
            }
            toastUndo = { [weak self] in self?.events = before }
            toast = text
            return
        }
        var done: [(EKEvent, Date, Date)] = []
        do {
            for (e, s, end) in moves {
                guard let ekEvent = ekEvents[e.id] else { continue }
                let original = (ekEvent.startDate!, ekEvent.endDate!)
                ekEvent.startDate = s
                ekEvent.endDate = end
                if let tag = TaskMarker.read(ekEvent.notes), tag.auto { ekEvent.notes = TaskMarker.write(ekEvent.notes, TaskTag(uid: tag.uid, auto: false)) }
                try ek.save(ekEvent, span: .thisEvent, commit: false)
                done.append((ekEvent, original.0, original.1))
            }
            try ek.commit()
        } catch {
            ek.reset()
            toast = "Couldn't move it: \(error.localizedDescription)"
            reload()
            return
        }
        for (e, s, end) in moves { if let i = events.firstIndex(where: { $0.id == e.id }) { events[i] = e.moved(s, end) } }
        toastUndo = { [weak self] in
            guard let self else { return }
            for (ekEvent, s, end) in done {
                ekEvent.startDate = s
                ekEvent.endDate = end
                try? self.ek.save(ekEvent, span: .thisEvent, commit: false)
            }
            try? self.ek.commit()
            self.reload()
        }
        toast = text
        reload()
    }

    func setFlex(_ e: Event, _ flex: Flex?) {
        if sample {
            if let i = events.firstIndex(where: { $0.id == e.id }) {
                var copy = events[i]
                copy.rawNotes = FlexMarker.write(copy.rawNotes, flex)
                events[i] = copy
            }
            return
        }
        guard let ekEvent = ekEvents[e.id] else { return }
        let notes = FlexMarker.write(ekEvent.notes, flex)
        ekEvent.notes = notes.isEmpty ? nil : notes
        do {
            try ek.save(ekEvent, span: e.recurring ? .futureEvents : .thisEvent)
            reload()
        } catch {
            toast = "Couldn't save it: \(error.localizedDescription)"
        }
    }

    func travel(of e: Event) -> [Event] {
        guard let g = e.group else { return [] }
        return events.filter { $0.id != e.id && $0.group == GroupTag(id: g.id, secondary: true) }
    }

    func addTravel(_ e: Event, minutes: Int) {
        let id = e.group?.id ?? GroupMarker.newId()
        let legs = [
            ("Travel to \(e.title)", e.start.addingTimeInterval(TimeInterval(-minutes * 60)), e.start),
            ("Travel back from \(e.title)", e.end, e.end.addingTimeInterval(TimeInterval(minutes * 60))),
        ]
        let legNotes = GroupMarker.write(EnergyMarker.write(nil, .low), GroupTag(id: id, secondary: true))
        if sample {
            guard let i = events.firstIndex(where: { $0.id == e.id }) else { return }
            events[i].rawNotes = GroupMarker.write(events[i].rawNotes, GroupTag(id: id, secondary: false))
            for (n, (title, s, end)) in legs.enumerated() {
                events.append(Event(id: "\(e.id)-t\(n)", ekId: "\(e.id)-t\(n)", title: title, start: s, end: end, allDay: false, location: nil, notes: nil, color: e.color,
                                    calendarId: e.calendarId, calendarTitle: e.calendarTitle, writable: true, recurring: false, energy: .low, meet: nil, reply: nil, rawNotes: legNotes))
            }
            toast = "Travel added around \(e.title)"
            return
        }
        guard let main = ekEvents[e.id] else { return }
        var made: [EKEvent] = []
        do {
            let notes = GroupMarker.write(main.notes, GroupTag(id: id, secondary: false))
            main.notes = notes
            try ek.save(main, span: .thisEvent, commit: false)
            for (title, s, end) in legs {
                let leg = EKEvent(eventStore: ek)
                leg.title = title
                leg.startDate = s
                leg.endDate = end
                leg.calendar = main.calendar
                leg.notes = legNotes
                try ek.save(leg, span: .thisEvent, commit: false)
                made.append(leg)
            }
            try ek.commit()
        } catch {
            ek.reset()
            toast = "Couldn't add travel: \(error.localizedDescription)"
            reload()
            return
        }
        toastUndo = { [weak self] in
            guard let self else { return }
            for leg in made { try? self.ek.remove(leg, span: .thisEvent, commit: false) }
            main.notes = GroupMarker.write(main.notes, nil)
            try? self.ek.save(main, span: .thisEvent, commit: false)
            try? self.ek.commit()
            self.reload()
        }
        toast = "Travel added around \(e.title)"
        reload()
    }

    func removeTravel(_ e: Event) {
        let legs = travel(of: e)
        if sample {
            events.removeAll { l in legs.contains { $0.id == l.id } }
            if let i = events.firstIndex(where: { $0.id == e.id }) { events[i].rawNotes = GroupMarker.write(events[i].rawNotes, nil) }
            toast = "Travel removed"
            return
        }
        do {
            for l in legs { if let x = ekEvents[l.id] { try ek.remove(x, span: .thisEvent, commit: false) } }
            if let main = ekEvents[e.id] {
                let notes = GroupMarker.write(main.notes, nil)
                main.notes = notes.isEmpty ? nil : notes
                try ek.save(main, span: .thisEvent, commit: false)
            }
            try ek.commit()
            toast = "Travel removed"
        } catch {
            ek.reset()
            toast = "Couldn't remove travel: \(error.localizedDescription)"
        }
        reload()
    }

    func openInCalendar(_ e: Event) {
        let id = e.ekId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed) ?? e.ekId
        if let url = URL(string: "ical://ekevent/\(id)?method=show&options=more"), NSWorkspace.shared.open(url) { return }
        NSWorkspace.shared.open(URL(fileURLWithPath: "/System/Applications/Calendar.app"))
    }

    // MARK: Day load and gap suggestions

    private func blocks(on day: Date) -> [Block] {
        visible.filter { !$0.allDay && !$0.declined && $0.occurs(on: day) }.map { Block(title: $0.title, start: $0.start, end: $0.end, energy: $0.energy) }
    }

    func load(on day: Date) -> Load { DayLoad.level(blocks(on: day)) }

    func suggestions(on day: Date) -> [GapSuggestion] {
        let cal = Calendar.current
        guard cal.startOfDay(for: day) <= cal.date(byAdding: .day, value: 1, to: cal.startOfDay(for: now))! else { return [] }
        let slots = prefs.quickSchedules.map { QuickSlot(name: $0.name, minutes: $0.minutes, flexible: $0.flexible, maxMinutes: $0.maxMinutes, energy: $0.energy) }
        return GapSuggestions.forDay(day, now: now, busy: blocks(on: day), slots: slots)
    }

    func fit(_ g: GapSuggestion) {
        if sample {
            toast = "\(g.slot.name) added at \(Fmt.time.string(from: g.start))"
            return
        }
        let named = prefs.quickSchedules.first { $0.name == g.slot.name }?.calendar
        guard let cal = named.flatMap({ name in writableCalendars.first { $0.title.caseInsensitiveCompare(name) == .orderedSame } }) ?? calendarFor(tags: []) else {
            toast = "No calendar you can write to"
            return
        }
        let e = EKEvent(eventStore: ek)
        e.title = g.slot.name
        e.startDate = g.start
        e.endDate = g.end
        e.calendar = cal
        let notes = EnergyMarker.write(nil, g.slot.energy)
        e.notes = notes.isEmpty ? nil : notes
        do {
            try ek.save(e, span: .thisEvent)
            toastUndo = { [weak self] in
                guard let self else { return }
                try? self.ek.remove(e, span: .thisEvent)
                self.reload()
            }
            toast = "\(g.slot.name) added at \(Fmt.time.string(from: g.start))"
            reload()
        } catch {
            toast = "Couldn't add it: \(error.localizedDescription)"
        }
    }

    // MARK: Tasks

    func complete(_ t: TaskItem) {
        let later = events.filter { $0.task?.uid == t.uid && $0.start > Date() }
        guard let r = ekReminders[t.id] else {
            if sample {
                tasks.removeAll { $0.id == t.id }
                events.removeAll { e in later.contains { $0.id == e.id } }
            }
            return
        }
        r.isCompleted = true
        do {
            try ek.save(r, commit: true)
            for e in later { if let x = ekEvents[e.id] { try? ek.remove(x, span: .thisEvent, commit: false) } }
            try? ek.commit()
            toast = "Done: \(t.title)" + (later.isEmpty ? "" : " · its planned slot is cleared")
            reload()
        } catch {
            toast = "Couldn't update it: \(error.localizedDescription)"
        }
    }

    func schedule(_ t: TaskItem, _ due: Date?, withTime: Bool) {
        guard let r = ekReminders[t.id] else { return }
        r.dueDateComponents = due.map { Self.components($0, withTime: withTime) }
        r.alarms?.forEach(r.removeAlarm)
        if let due, withTime { r.addAlarm(EKAlarm(absoluteDate: due)) }
        do {
            try ek.save(r, commit: true)
            toast = due.map { "Scheduled for \(Fmt.dayTitle($0).lowercased())\(withTime ? " \(Fmt.time.string(from: $0))" : "")" } ?? "Date removed"
            reload()
        } catch {
            toast = "Couldn't reschedule it: \(error.localizedDescription)"
        }
    }

    func addTask(title: String, listId: String?, due: Date?) {
        guard let list = lists.first(where: { $0.calendarIdentifier == listId }) ?? defaultList() else { return }
        let r = EKReminder(eventStore: ek)
        r.title = title
        r.calendar = list
        r.dueDateComponents = due.map { Self.components($0, withTime: false) }
        do {
            try ek.save(r, commit: true)
            reload()
        } catch {
            toast = "Couldn't add it: \(error.localizedDescription)"
        }
    }

    struct Draft {
        let title: String
        let start: Date
        let end: Date
        let notes: String?
        let location: String?
        let calendarId: String?
    }

    private func draft(_ e: Event) -> Draft {
        Draft(title: e.title, start: e.start, end: e.end, notes: e.rawNotes, location: e.location, calendarId: e.calendarId)
    }

    @discardableResult
    private func create(_ drafts: [Draft]) -> [String] {
        if sample {
            var ids: [String] = []
            for d in drafts {
                let id = "s\(UUID().uuidString.prefix(8))"
                let like = events.first { $0.calendarId == d.calendarId }
                events.append(Event(id: id, ekId: id, title: d.title, start: d.start, end: d.end, allDay: false, location: d.location, notes: nil,
                                    color: like?.color ?? .accentColor, calendarId: d.calendarId ?? "Personal", calendarTitle: like?.calendarTitle ?? "Personal",
                                    writable: true, recurring: false, energy: EnergyMarker.read(d.notes), meet: nil, reply: nil, rawNotes: d.notes))
                ids.append(id)
            }
            events.sort { $0.start < $1.start }
            return ids
        }
        var made: [EKEvent] = []
        do {
            for d in drafts {
                guard let cal = d.calendarId.flatMap({ id in writableCalendars.first { $0.calendarIdentifier == id } }) ?? calendarFor(tags: []) else { continue }
                let e = EKEvent(eventStore: ek)
                e.title = d.title
                e.startDate = d.start
                e.endDate = d.end
                e.notes = d.notes
                e.location = d.location
                e.calendar = cal
                try ek.save(e, span: .thisEvent, commit: false)
                made.append(e)
            }
            try ek.commit()
        } catch {
            ek.reset()
            toast = "Couldn't add it: \(error.localizedDescription)"
            return []
        }
        reload()
        return made.map { "\($0.eventIdentifier ?? $0.calendarItemIdentifier)@\(Int($0.startDate.timeIntervalSince1970))" }
    }

    private func remove(_ ids: [String]) {
        if sample {
            events.removeAll { ids.contains($0.id) }
            return
        }
        for id in ids { if let x = ekEvents[id] { try? ek.remove(x, span: .thisEvent, commit: false) } }
        try? ek.commit()
        reload()
    }

    func duplicate(_ e: Event, to start: Date) {
        let notes = GroupMarker.write(TaskMarker.read(e.rawNotes).map { TaskMarker.write(e.rawNotes, TaskTag(uid: $0.uid, auto: false)) } ?? e.rawNotes, nil)
        let ids = create([Draft(title: e.title, start: start, end: start.addingTimeInterval(e.end.timeIntervalSince(e.start)), notes: notes.isEmpty ? nil : notes, location: e.location, calendarId: e.writable ? e.calendarId : nil)])
        guard !ids.isEmpty else { return }
        toastUndo = { [weak self] in self?.remove(ids) }
        toast = "Copied \(e.title) to \(Fmt.dayTitle(start).lowercased()) \(Fmt.time.string(from: start))"
    }

    func setLength(_ t: TaskItem, _ minutes: Int?) {
        guard let r = ekReminders[t.id] else {
            if sample, let i = tasks.firstIndex(where: { $0.id == t.id }) { tasks[i].length = minutes }
            return
        }
        let notes = LengthMarker.write(r.notes, minutes)
        r.notes = notes.isEmpty ? nil : notes
        do {
            try ek.save(r, commit: true)
            reload()
        } catch {
            toast = "Couldn't update it: \(error.localizedDescription)"
        }
    }

    func slots(of t: TaskItem) -> [Event] {
        events.filter { $0.task?.uid == t.uid && $0.end > now }.sorted { $0.start < $1.start }
    }

    func timebox(_ t: TaskItem, at start: Date) {
        let end = start.addingTimeInterval(TimeInterval((t.length ?? 30) * 60))
        let ids = create([Draft(title: t.title, start: start, end: end, notes: TaskMarker.write(nil, TaskTag(uid: t.uid, auto: false)), location: nil, calendarId: nil)])
        guard !ids.isEmpty else { return }
        toastUndo = { [weak self] in self?.remove(ids) }
        toast = "\(t.title) planned for \(Fmt.dayTitle(start).lowercased()) \(Fmt.time.string(from: start))"
    }

    private func autoPlanIfNeeded() {
        guard prefs.autoPlan, !sample else { return }
        let today = Fmt.day.string(from: Date())
        guard UserDefaults.standard.string(forKey: "lastPlanDay") != today else { return }
        UserDefaults.standard.set(today, forKey: "lastPlanDay")
        planTasks(quiet: true)
    }

    func planTasks(quiet: Bool = false) {
        let cal = Calendar.current
        let now = Date()
        let day0 = cal.startOfDay(for: now)
        func minute(_ d: Date) -> Int { Int((d.timeIntervalSince(day0) / 60).rounded()) }
        func date(_ m: Int) -> Date { day0.addingTimeInterval(TimeInterval(m * 60)) }
        let open = tasks.filter { $0.length != nil && !$0.uid.isEmpty }
        let openIds = Set(open.map(\.uid))
        let blocks = events.filter { $0.task != nil }
        let replace = blocks.filter { $0.start > now && ($0.task!.auto || !openIds.contains($0.task!.uid)) }
        let replaceIds = Set(replace.map(\.id))
        let held = Set(blocks.filter { !replaceIds.contains($0.id) && $0.end > now }.map { $0.task!.uid })
        let todo = open.filter { !held.contains($0.uid) }
        let busy = visible.filter { !$0.allDay && !$0.declined && !$0.background && $0.end > now && !replaceIds.contains($0.id) && $0.end.timeIntervalSince($0.start) < 86400 }
            .map { Span(minute($0.start), minute($0.end)) }
        let specs = todo.map { t in
            TaskSpec(id: t.uid, length: t.length!, deadline: t.due.map { t.hasTime ? minute($0) : minute(cal.date(byAdding: .day, value: 1, to: cal.startOfDay(for: $0))!) }, priority: t.priority)
        }
        let plan = TaskPlanner.plan(specs, busy: busy, from: minute(now) + 10, windows: TaskPlanner.windows(days: 14, dayStart: prefs.planStart, dayEnd: prefs.planEnd))
        var kept: Set<String> = []
        var drafts: [Draft] = []
        for t in todo {
            guard let span = plan.placed[t.uid] else { continue }
            if let same = replace.first(where: { $0.task?.uid == t.uid && minute($0.start) == span.start && minute($0.end) == span.end }) {
                kept.insert(same.id)
                continue
            }
            drafts.append(Draft(title: t.title, start: date(span.start), end: date(span.end), notes: TaskMarker.write(nil, TaskTag(uid: t.uid, auto: true)), location: nil, calendarId: nil))
        }
        let dropped = replace.filter { !kept.contains($0.id) }
        if dropped.isEmpty && drafts.isEmpty {
            if !quiet { toast = open.isEmpty ? "Give a task a length to plan it" : "Your tasks are already planned" }
            return
        }
        let restore = dropped.map(draft)
        remove(dropped.map(\.id))
        let ids = create(drafts)
        let late = todo.filter { plan.late.contains($0.uid) }
        toastUndo = { [weak self] in
            self?.remove(ids)
            self?.create(restore)
        }
        toast = (drafts.isEmpty ? "Cleared \(dropped.count) old slot\(dropped.count == 1 ? "" : "s")" : "Planned \(drafts.count) task\(drafts.count == 1 ? "" : "s")")
            + (late.isEmpty ? "" : " · \(late.count == 1 ? "\(late[0].title) doesn't" : "\(late.count) don't") fit before the due date")
    }

    // MARK: Heads-up and focus

    private var notificationsAvailable: Bool { Bundle.main.bundleIdentifier != nil && !sample }

    private func scheduleHeadsUps() {
        guard notificationsAvailable else { return }
        let center = UNUserNotificationCenter.current()
        let lead = TimeInterval(prefs.leadMinutes * 60)
        let ids = (0..<40).map { "headsup-\($0)" }
        center.removePendingNotificationRequests(withIdentifiers: ids)
        guard lead > 0 else { return }
        let horizon = Date().addingTimeInterval(36 * 3600)
        let upcoming = visible.filter { !$0.allDay && !$0.declined && $0.start.addingTimeInterval(-lead) > Date() && $0.start < horizon }.prefix(ids.count)
        for (i, e) in upcoming.enumerated() {
            let at = e.start.addingTimeInterval(-lead)
            let before = visible.first { !$0.allDay && !$0.declined && $0.id != e.id && $0.start <= at && $0.end > at }
            let content = UNMutableNotificationContent()
            content.title = before.map { "Wrap up \($0.title) → \(e.title)" } ?? "\(e.title) in \(prefs.leadMinutes) min"
            content.body = [Fmt.time.string(from: e.start), e.location].compactMap { $0 }.joined(separator: " · ")
            content.sound = .default
            if let meet = e.meet {
                content.categoryIdentifier = "meet"
                content.userInfo = ["meet": meet.absoluteString]
            }
            let trigger = UNTimeIntervalNotificationTrigger(timeInterval: max(1, at.timeIntervalSinceNow), repeats: false)
            center.add(UNNotificationRequest(identifier: ids[i], content: content, trigger: trigger))
        }
    }

    private func scheduleFocusEnd() {
        guard notificationsAvailable else { return }
        let center = UNUserNotificationCenter.current()
        center.removePendingNotificationRequests(withIdentifiers: ["focus"])
        guard let f = focus, f.end > Date() else { return }
        let content = UNMutableNotificationContent()
        content.title = "Time's up: \(f.title)"
        content.body = "Wrap up, or give it 10 more minutes"
        content.sound = .default
        center.add(UNNotificationRequest(identifier: "focus", content: content, trigger: UNTimeIntervalNotificationTrigger(timeInterval: f.end.timeIntervalSinceNow, repeats: false)))
    }

    func startFocus(minutes: Int) {
        let start = Date()
        focus = FocusTimer(title: Blocks.current(visible, at: start)?.title ?? "Focus", start: start, end: start.addingTimeInterval(TimeInterval(minutes * 60)))
    }

    // MARK: Hermes

    var hermesReady: Bool { HermesClient.normalize(prefs.hermesURL) != nil && !hermesKey.isEmpty }

    private func client() -> HermesClient? {
        if let hermes { return hermes }
        guard let url = HermesClient.normalize(prefs.hermesURL), !hermesKey.isEmpty else { return nil }
        hermes = HermesClient(baseURL: url, key: hermesKey, conversation: prefs.hermesConversation)
        return hermes
    }

    func testHermes() async -> String {
        guard let c = client() else { return "Fill in the URL and the key" }
        do {
            let n = try await c.models()
            return "Connected · \(n) model\(n == 1 ? "" : "s")"
        } catch {
            return error.localizedDescription
        }
    }

    func run(_ request: PlanRequest) {
        guard !thinking else { return }
        guard let c = client() else {
            toast = "Connect Hermes in Settings first"
            return
        }
        thinking = true
        runStatus = request.title
        let ctx = planContext(days: request.contextDays)
        Task {
            var result = PlanResult(title: request.title, text: "")
            do {
                let reply = try await c.send(request.prompt, context: ctx, onControl: { ctl in
                    Task { @MainActor in self.control = ctl }
                }, onStatus: { s in
                    Task { @MainActor in self.runStatus = s }
                })
                result.text = reply.text
                result.proposals = reply.proposals
            } catch {
                result.text = "Couldn't reach Hermes: \(error.localizedDescription)"
                result.failed = true
            }
            results.insert(result, at: 0)
            if results.count > 6 { results.removeLast() }
            thinking = false
            runStatus = nil
            control = nil
        }
    }

    func applyAll(_ result: PlanResult) {
        for p in result.proposals where !result.applied.contains(p.id) {
            guard let current = results.first(where: { $0.id == result.id }) else { return }
            apply(p, in: current)
        }
    }

    func answer(_ choice: String) {
        guard let ctl = control, let c = client() else { return }
        control = nil
        Task {
            do {
                if ctl.isClarify { try await c.clarify(ctl, answer: choice) } else { try await c.approve(ctl, choice: choice) }
            } catch {
                toast = "Couldn't answer: \(error.localizedDescription)"
            }
        }
    }

    private func planContext(days: Int) -> PlanContext {
        let cal = Calendar.current
        let today = cal.startOfDay(for: Date())
        let horizon = cal.date(byAdding: .day, value: max(2, days), to: today)!
        let evs = visible.filter { !$0.allDay && !$0.declined && $0.end > today && $0.start < horizon }
        planIds = Dictionary(uniqueKeysWithValues: evs.enumerated().map { ($0.offset + 1, $0.element.id) })
        let todos = Array(tasks.filter { $0.due.map { $0 < horizon } ?? true }.prefix(40))
        planTodos = Dictionary(uniqueKeysWithValues: todos.enumerated().map { (1000 + $0.offset, $0.element) })
        return PlanContext(
            now: Date(),
            events: evs.enumerated().map { i, e in
                PlanEvent(id: i + 1, title: e.title, start: e.start, end: e.end, location: e.location, energy: e.energy, movable: e.writable && !e.recurring)
            },
            todos: todos.enumerated().map { i, t in PlanTodo(id: 1000 + i, title: t.title, due: t.due) },
            calendars: writableCalendars.map(\.title),
            warnings: DayChecks.overload(day: today, blocks: evs.map { Block(title: $0.title, start: $0.start, end: $0.end, energy: $0.energy) })
        )
    }

    func apply(_ p: Proposal, in result: PlanResult) {
        do {
            switch p.kind {
            case .scheduleTodo:
                guard let t = p.refId.flatMap({ planTodos[$0] }), let start = p.start else {
                    toast = "That to-do isn't open any more"
                    return
                }
                schedule(t, start, withTime: true)
            case .moveEvent:
                guard let id = p.refId.flatMap({ planIds[$0] }), let e = ekEvents[id], let start = p.start else {
                    toast = "That event isn't in view any more"
                    return
                }
                let length = e.endDate.timeIntervalSince(e.startDate)
                e.startDate = start
                e.endDate = p.end ?? start.addingTimeInterval(length)
                try ek.save(e, span: .thisEvent)
                toast = "Moved \(e.title ?? "event")"
            default:
                guard let start = p.start else { return }
                let isWake = p.kind == .wake
                let cal = (isWake ? writableCalendars.first { $0.title.caseInsensitiveCompare("Alarms") == .orderedSame } : nil)
                    ?? p.calendar.flatMap { name in writableCalendars.first { $0.title.caseInsensitiveCompare(name) == .orderedSame } }
                    ?? calendarFor(tags: [])
                guard let cal else {
                    toast = "No calendar you can write to"
                    return
                }
                let e = EKEvent(eventStore: ek)
                e.title = isWake ? "⏰ Wake up" : (p.kind == .bedtime && p.title.isEmpty ? "Bedtime" : p.title)
                e.startDate = start
                e.endDate = p.end ?? start.addingTimeInterval(isWake ? 300 : 1800)
                e.calendar = cal
                try ek.save(e, span: .thisEvent)
                toast = "Added \(e.title ?? "") to \(cal.title)"
            }
            if let i = results.firstIndex(where: { $0.id == result.id }) { results[i].applied.insert(p.id) }
            reload()
        } catch {
            toast = "Couldn't apply it: \(error.localizedDescription)"
        }
    }

    // MARK: Sample data

    private func loadSample() {
        calendarAccess = .granted
        reminderAccess = .granted
        let cal = Calendar.current
        let today = cal.startOfDay(for: Date())
        func at(_ day: Int, _ h: Int, _ m: Int = 0) -> Date { cal.date(byAdding: .minute, value: day * 1440 + h * 60 + m, to: today)! }
        let hour = cal.component(.hour, from: Date())
        func ev(_ id: Int, _ title: String, _ s: Date, _ e: Date, _ color: Color, _ cal: String, loc: String? = nil, meet: Bool = false, energy: Energy? = nil, reply: Event.Reply? = nil, allDay: Bool = false, notes: String? = nil) -> Event {
            Event(id: "s\(id)", ekId: "s\(id)", title: title, start: s, end: e, allDay: allDay, location: loc, notes: nil, color: color, calendarId: cal, calendarTitle: cal,
                  writable: true, recurring: false, energy: energy, meet: meet ? URL(string: "https://meet.google.com/abc-defg-hij") : nil, reply: reply, rawNotes: notes)
        }
        events = [
            ev(1, "Deep work", at(0, hour - 1), at(0, hour, 40), .purple, "Personal", energy: .high),
            ev(2, "Design sync", at(0, hour, 45), at(0, hour + 1, 15), .blue, "Work", meet: true, reply: .pending),
            ev(3, "Lunch with Sam", at(0, hour + 2), at(0, hour + 3), .purple, "Personal", loc: "Café Flore", energy: .low),
            ev(4, "Dentist", at(0, hour + 4), at(0, hour + 4, 45), .orange, "Health", loc: "20 rue de Rivoli"),
            ev(5, "Mom's birthday", at(1, 0), at(2, 0), .purple, "Personal", allDay: true),
            ev(6, "Team review", at(1, 10), at(1, 11), .blue, "Work", loc: "Office", meet: true),
            ev(7, "Climbing", at(1, 18, 30), at(1, 20), .orange, "Health", loc: "Climbing District", energy: .high),
            ev(8, "1:1 with Maya", at(2, 9, 30), at(2, 10), .blue, "Work", reply: .declined),
        ]
        events += [
            ev(20, "🔴 ⚡17 heavy", at(0, 0), at(1, 0), .blue, "Work", allDay: true),
            ev(21, "No-meeting day", at(0, 0), at(1, 0), .orange, "Health", allDay: true),
            ev(22, "Julie à la maison", at(0, 0), at(3, 0), .purple, "Personal", allDay: true),
            ev(23, "Brass Monkey · prototype et implémentation", at(0, 9), at(0, 12), .blue, "Work"),
            ev(24, "Morning review", at(0, 11, 40), at(0, 12), .orange, "Health"),
            ev(25, "💊 LP ×2", at(0, 11, 55), at(0, 12), .purple, "Personal"),
            ev(26, "Lunch", at(0, 12), at(0, 13), .green, "Personal"),
            ev(27, "Nap · tentative", at(0, 13), at(0, 14), .green, "Personal"),
            ev(28, "Résilier la box RED", at(0, 14), at(0, 14, 45), .blue, "Work"),
            ev(29, "Focus and ⚡ Inbox", at(0, 15), at(0, 15, 45), .red, "Work"),
            ev(30, "Daily retro", at(0, 16), at(0, 16, 30), .orange, "Health"),
            ev(31, "Lunch", at(1, 12), at(1, 13), .green, "Personal"),
            ev(32, "Focus intensif · préparation TD", at(1, 14), at(1, 16), .blue, "Work"),
            ev(33, "Off-screen reset", at(1, 10, 30), at(1, 13), .red, "Health"),
            ev(34, "← home · après TD", at(1, 13), at(1, 14, 15), .pink, "Personal"),
            ev(35, "Travail · Focus", at(2, 14), at(2, 14, 30), .blue, "Work"),
            ev(36, "Xmas tracking sync", at(2, 14, 30), at(2, 15, 30), .red, "Work", meet: true),
            ev(37, "Long stay", at(2, 8), at(4, 20), .teal, "Personal"),
            ev(40, "Out of office", at(1, 8), at(1, 18), .gray, "Work", notes: "[flex: background]"),
            ev(41, "Travel to Bank", at(2, 10, 30), at(2, 11), .orange, "Personal", energy: .low, notes: "[group: gbank1 secondary]\n[energy: low]"),
            ev(42, "Bank", at(2, 11), at(2, 12), .orange, "Personal", loc: "BNP, bd Saint-Michel", notes: "[group: gbank1]"),
            ev(43, "Travel back from Bank", at(2, 12), at(2, 12, 30), .orange, "Personal", energy: .low, notes: "[group: gbank1 secondary]\n[energy: low]"),
            ev(44, "Lunch", at(2, 12, 30), at(2, 13, 30), .green, "Personal"),
            ev(45, "Sleep / wind down", at(1, 22, 30), at(2, 7), .mint, "Personal"),
            ev(46, "→ Office", at(3, 8, 30), at(3, 9), .pink, "Personal", notes: "[group: goffice secondary]"),
            ev(47, "Office · La Défense", at(3, 9), at(3, 17), .indigo, "Work", loc: "Tour First", notes: "[flex: background]\n[group: goffice]"),
            ev(48, "← home", at(3, 17), at(3, 17, 30), .pink, "Personal", notes: "[group: goffice secondary]"),
            ev(49, "Call with Sam", at(3, 11), at(3, 11, 30), .blue, "Work"),
            ev(50, "Gym", at(3, 17, 30), at(3, 18, 30), .orange, "Health"),
        ]
        tasks = [
            TaskItem(id: "t1", title: "Send the invoice", notes: nil, due: at(-1, 0), hasTime: false, listId: "l1", listTitle: "Work", color: .blue, priority: 1, recurring: false, uid: "t1", length: 30),
            TaskItem(id: "t2", title: "Call the bank", notes: nil, due: at(0, hour + 5), hasTime: true, listId: "l2", listTitle: "Personal", color: .purple, priority: 0, recurring: false, uid: "t2", length: 15),
            TaskItem(id: "t3", title: "Water the plants", notes: nil, due: at(1, 0), hasTime: false, listId: "l2", listTitle: "Personal", color: .purple, priority: 0, recurring: true, uid: "t3"),
            TaskItem(id: "t4", title: "Book train to Lyon", notes: nil, due: nil, hasTime: false, listId: "l2", listTitle: "Personal", color: .purple, priority: 0, recurring: false, uid: "t4", length: 45),
            TaskItem(id: "t5", title: "Write the quarterly report", notes: nil, due: at(3, 0), hasTime: false, listId: "l1", listTitle: "Work", color: .blue, priority: 1, recurring: false, uid: "t5", length: 120),
        ]
        results = [
            PlanResult(title: "Admin block · today", text: "There's a quiet stretch after the dentist — 40 minutes fits before your energy drops.", proposals: [
                Proposal(kind: .addBlock, refId: nil, title: "Admin block", start: at(0, hour + 5), end: at(0, hour + 5, 40), reason: "Low-energy slot, no clash", blockType: "focus", calendar: "Work"),
            ]),
        ]
    }
}
