import Foundation

public struct PlanEvent: Sendable {
    public let id: Int
    public let title: String
    public let start: Date
    public let end: Date
    public let location: String?
    public let energy: Energy?
    public let movable: Bool

    public init(id: Int, title: String, start: Date, end: Date, location: String?, energy: Energy?, movable: Bool) {
        self.id = id
        self.title = title
        self.start = start
        self.end = end
        self.location = location
        self.energy = energy
        self.movable = movable
    }
}

public struct PlanTodo: Sendable {
    public let id: Int
    public let title: String
    public let due: Date?

    public init(id: Int, title: String, due: Date?) {
        self.id = id
        self.title = title
        self.due = due
    }
}

public struct PlanContext: Sendable {
    public let now: Date
    public let events: [PlanEvent]
    public let todos: [PlanTodo]
    public let calendars: [String]
    public let warnings: [String]
    public let curve: EnergyCurve

    public init(now: Date, events: [PlanEvent], todos: [PlanTodo], calendars: [String], warnings: [String], curve: EnergyCurve = .standard) {
        self.now = now
        self.events = events
        self.todos = todos
        self.calendars = calendars
        self.warnings = warnings
        self.curve = curve
    }

    public func render(calendar cal: Calendar = .current) -> String {
        let ts = DateFormatter()
        ts.locale = Locale(identifier: "en_US_POSIX")
        ts.calendar = cal
        ts.timeZone = cal.timeZone
        ts.dateFormat = "EEE yyyy-MM-dd HH:mm"
        var out = ""
        func line(_ s: String) { out += s + "\n" }
        line("Now: \(ts.string(from: now))")
        line("Current energy: \(curve.level(at: cal.component(.hour, from: now)).label)")
        line("Typical energy by hour (1 low .. 3 high), 0-23: " + curve.hourly.map { String(format: "%.1f", locale: Locale(identifier: "en_US_POSIX"), $0) }.joined(separator: ","))
        line("Last sleep: unknown")
        if !calendars.isEmpty { line("Calendars you can write to: \(calendars.joined(separator: ", "))") }
        if !warnings.isEmpty { line("Heads-up for today: \(warnings.joined(separator: "; "))") }
        line("Commute: home='unknown', work='unknown', usual 30 min by transit")
        line("Events (id | start | end | title | location | energy | movable):")
        for e in events {
            line("- \(e.id) | \(ts.string(from: e.start)) | \(ts.string(from: e.end)) | \(e.title) | \(e.location ?? "-") | \(e.energy?.label ?? "-") | \(e.movable ? "yes" : "no")")
        }
        line("Open to-dos (id | title | energy | minutes | due):")
        for t in todos {
            line("- \(t.id) | \(t.title) | - | 30 | \(t.due.map { ts.string(from: $0) } ?? "-")")
        }
        return out
    }
}

public enum ProposalKind: String, Sendable {
    case scheduleTodo = "schedule_todo"
    case moveEvent = "move_event"
    case addBlock = "add_block"
    case bedtime
    case wake
}

public struct Proposal: Sendable, Identifiable {
    public let id = UUID()
    public let kind: ProposalKind
    public let refId: Int?
    public let title: String
    public let start: Date?
    public let end: Date?
    public let reason: String
    public let blockType: String?
    public let calendar: String?

    public init(kind: ProposalKind, refId: Int?, title: String, start: Date?, end: Date?, reason: String, blockType: String? = nil, calendar: String? = nil) {
        self.kind = kind
        self.refId = refId
        self.title = title
        self.start = start
        self.end = end
        self.reason = reason
        self.blockType = blockType
        self.calendar = calendar
    }
}

public enum PlanRules {
    public static func validate(_ proposals: [Proposal], _ ctx: PlanContext) -> [Proposal] {
        let events = Dictionary(uniqueKeysWithValues: ctx.events.map { ($0.id, $0) })
        let todos = Set(ctx.todos.map(\.id))
        return proposals.filter { p in
            switch p.kind {
            case .scheduleTodo: return p.refId.map(todos.contains) == true && (p.start ?? .distantPast) > ctx.now.addingTimeInterval(-300)
            case .moveEvent: return p.refId.flatMap { events[$0] }?.movable == true && (p.start ?? .distantPast) > ctx.now
            case .addBlock: return p.start != nil && p.end != nil && p.end! > p.start! && p.end! > ctx.now
            case .bedtime: return p.start != nil
            case .wake: return (p.start ?? .distantPast) > ctx.now
            }
        }
    }

    public static func extract(_ text: String, calendar cal: Calendar = .current) -> (String, [Proposal]) {
        guard let re = try? NSRegularExpression(pattern: "```remindr-plan\\s*(\\{.*?\\})\\s*```", options: [.dotMatchesLineSeparators]),
              let m = re.firstMatch(in: text, range: NSRange(text.startIndex..., in: text)),
              let whole = Range(m.range, in: text), let body = Range(m.range(at: 1), in: text) else {
            return (text.trimmingCharacters(in: .whitespacesAndNewlines), [])
        }
        var prose = text
        prose.removeSubrange(whole)
        prose = prose.trimmingCharacters(in: .whitespacesAndNewlines)
        struct Item: Decodable {
            var kind: String?, refId: String?, title: String?, start: String?, end: String?, reason: String?, blockType: String?, calendar: String?
        }
        struct Out: Decodable { var summary: String?; var items: [Item]? }
        guard let out = try? JSONDecoder().decode(Out.self, from: Data(text[body].utf8)) else { return (prose, []) }
        let fmt = DateFormatter()
        fmt.locale = Locale(identifier: "en_US_POSIX")
        fmt.calendar = cal
        fmt.timeZone = cal.timeZone
        fmt.dateFormat = "yyyy-MM-dd'T'HH:mm"
        func date(_ s: String?) -> Date? { s.flatMap { $0.count >= 16 ? fmt.date(from: String($0.prefix(16))) : nil } }
        func nonEmpty(_ s: String?) -> String? { (s?.isEmpty ?? true) ? nil : s }
        let proposals = (out.items ?? []).compactMap { i -> Proposal? in
            guard let kind = ProposalKind(rawValue: (i.kind ?? "").lowercased()) else { return nil }
            return Proposal(kind: kind, refId: i.refId.flatMap { Int($0) }, title: i.title ?? "", start: date(i.start), end: date(i.end),
                            reason: i.reason ?? "", blockType: nonEmpty(i.blockType), calendar: nonEmpty(i.calendar))
        }
        return (prose.isEmpty ? (out.summary ?? "") : prose, proposals)
    }
}
