import Foundation

public enum PlanHorizon: String, CaseIterable, Sendable {
    case today, tomorrow, week, month

    public var label: String {
        switch self {
        case .today: "Today"
        case .tomorrow: "Tomorrow"
        case .week: "This week"
        case .month: "This month"
        }
    }

    public var phrase: String {
        switch self {
        case .today: "sometime later today"
        case .tomorrow: "sometime tomorrow"
        case .week: "sometime in the next 7 days"
        case .month: "sometime in the next 30 days"
        }
    }

    public var contextDays: Int {
        switch self {
        case .today: 1
        case .tomorrow: 2
        case .week: 7
        case .month: 30
        }
    }
}

public enum PlanRequest: Sendable {
    case quickSchedule(name: String, minutes: Int, flexible: Bool, maxMinutes: Int?, energy: Energy?, calendar: String?, horizon: PlanHorizon)
    case organize(PlanHorizon)
    case offload
    case loadMore
    case custom(String)

    public var title: String {
        switch self {
        case .quickSchedule(let name, _, _, _, _, _, let horizon): "\(name) · \(horizon.label.lowercased())"
        case .organize(let h): "Organize \(h == .week ? "the week" : h.label.lowercased())"
        case .offload: "Offload today"
        case .loadMore: "Load today more"
        case .custom(let text): text
        }
    }

    public var contextDays: Int {
        switch self {
        case .quickSchedule(_, _, _, _, _, _, let h): h.contextDays
        case .organize(let h): h.contextDays
        case .offload: 7
        case .loadMore: 1
        case .custom: 2
        }
    }

    public var prompt: String {
        switch self {
        case let .quickSchedule(name, minutes, flexible, maxMinutes, energy, calendar, horizon):
            var length = flexible
                ? "at least \(minutes) minutes long, and longer if there's room" + (maxMinutes.map { " (up to \($0) minutes)" } ?? "")
                : "exactly \(minutes) minutes long"
            if let energy { length += ", at a time when my energy is usually \(energy.label.lowercased())" }
            let where_ = calendar.map { " Put it in my \($0) calendar." } ?? ""
            return "Schedule one \(name) session \(horizon.phrase), \(length). Pick a free slot that doesn't clash with my events, leaves a few minutes of buffer around them, and fits my energy curve.\(where_) Reply with a single add_block item titled \"\(name)\"."
        case .organize(let h):
            let span = h == .week ? "the next 7 days" : h.label.lowercased()
            return "Organize \(span) for me: look at my events and open to-dos, schedule the to-dos into free time where my energy fits them, add short breaks and buffers around back-to-back events, and move movable events if it makes the day flow better. Keep it realistic, not packed."
        case .offload:
            return "Offload today: I need a lighter day. Push movable events and to-dos that can wait to the coming days (say where each goes), keep only what really matters today, and protect a lunch break and some recovery time."
        case .loadMore:
            return "Load today more: I have energy to spare. Fill my free time today with open to-dos and useful focus blocks that match my energy curve, with short breaks in between, without overbooking the evening."
        case .custom(let text):
            return text
        }
    }
}
