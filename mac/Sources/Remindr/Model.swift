import AppKit
import EventKit
import RemindrCore
import SwiftUI

struct Event: Identifiable, Hashable {
    let id: String
    let ekId: String
    let title: String
    var start: Date
    var end: Date
    let allDay: Bool
    let location: String?
    let notes: String?
    let color: Color
    let calendarId: String
    let calendarTitle: String
    let writable: Bool
    let recurring: Bool
    let energy: Energy?
    let meet: URL?
    let reply: Reply?
    var rawNotes: String? = nil
    var guests = false

    var background: Bool { FlexRules.isBackground(rawNotes) }
    var group: GroupTag? { GroupMarker.read(rawNotes) }
    var task: TaskTag? { rawNotes?.localizedCaseInsensitiveContains("[task: ") == true ? TaskMarker.read(rawNotes) : nil }

    func moved(_ start: Date, _ end: Date) -> Event {
        var copy = self
        copy.start = start
        copy.end = end
        return copy
    }

    enum Reply: Hashable {
        case pending, accepted, tentative, declined

        var label: String {
            switch self {
            case .pending: "Not answered yet"
            case .accepted: "Going"
            case .tentative: "Maybe"
            case .declined: "Not going"
            }
        }
    }

    var declined: Bool { reply == .declined }

    func occurs(on day: Date, _ cal: Calendar = .current) -> Bool {
        let from = cal.startOfDay(for: day)
        let to = cal.date(byAdding: .day, value: 1, to: from)!
        return start < to && end > from && !(allDay && end <= from)
    }

    func covers(_ day: Date, _ cal: Calendar = .current) -> Bool {
        let from = cal.startOfDay(for: day)
        return start <= from && end >= cal.date(byAdding: .day, value: 1, to: from)!
    }

    func timeLabel(_ cal: Calendar = .current) -> String {
        if allDay { return "All day" }
        return "\(Fmt.time.string(from: start)) – \(Fmt.time.string(from: end))"
    }
}

struct TaskItem: Identifiable, Hashable {
    let id: String
    let title: String
    let notes: String?
    let due: Date?
    let hasTime: Bool
    let listId: String
    let listTitle: String
    let color: Color
    let priority: Int
    let recurring: Bool
    var uid = ""
    var length: Int? = nil
}

struct FocusTimer: Equatable {
    let title: String
    let start: Date
    let end: Date
}

struct PlanResult: Identifiable {
    let id = UUID()
    let title: String
    var text: String
    var proposals: [Proposal] = []
    var applied: Set<UUID> = []
    var failed = false
}

enum Fmt {
    static let time: DateFormatter = {
        let f = DateFormatter()
        f.timeStyle = .short
        f.dateStyle = .none
        return f
    }()
    static let day: DateFormatter = {
        let f = DateFormatter()
        f.setLocalizedDateFormatFromTemplate("EEEdMMM")
        return f
    }()
    static let longDay: DateFormatter = {
        let f = DateFormatter()
        f.setLocalizedDateFormatFromTemplate("EEEEdMMMM")
        return f
    }()
    static let hour: DateFormatter = {
        let f = DateFormatter()
        f.setLocalizedDateFormatFromTemplate("j")
        return f
    }()
    static let month: DateFormatter = {
        let f = DateFormatter()
        f.setLocalizedDateFormatFromTemplate("MMMMyyyy")
        return f
    }()

    static func dayTitle(_ d: Date, _ cal: Calendar = .current) -> String {
        if cal.isDateInToday(d) { return "Today" }
        if cal.isDateInTomorrow(d) { return "Tomorrow" }
        return longDay.string(from: d)
    }

    static func duration(_ seconds: TimeInterval) -> String {
        let m = max(0, Int(seconds / 60))
        if m < 60 { return "\(m) min" }
        return m % 60 == 0 ? "\(m / 60) h" : "\(m / 60) h \(m % 60)"
    }

    static func countdown(_ seconds: TimeInterval) -> String {
        let s = max(0, Int(seconds))
        return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
    }
}

enum Blocks {
    static func current(_ events: [Event], at now: Date) -> Event? {
        events.filter { !$0.allDay && !$0.declined && $0.start <= now && $0.end > now }.max { $0.start < $1.start }
    }

    static func next(_ events: [Event], after now: Date, _ cal: Calendar = .current) -> Event? {
        events.filter { !$0.allDay && !$0.declined && $0.start > now && cal.isDate($0.start, inSameDayAs: now) }.min { $0.start < $1.start }
    }
}

extension Color {
    init(cg: CGColor?) {
        if let cg, let ns = NSColor(cgColor: cg) { self.init(nsColor: ns) } else { self = .accentColor }
    }
}
