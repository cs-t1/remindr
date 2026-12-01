import Foundation

public enum Load: Int, Sendable {
    case free, light, moderate, heavy

    public var label: String {
        switch self {
        case .free: "Free"
        case .light: "Light"
        case .moderate: "Moderate"
        case .heavy: "Heavy"
        }
    }
}

public enum DayLoad {
    public static func hours(_ blocks: [Block]) -> Double {
        blocks.reduce(0) { sum, b in
            let hours = max(0, b.end.timeIntervalSince(b.start)) / 3600
            let weight: Double = b.energy == .low ? 0.6 : b.energy == .high ? 1.5 : 1.0
            return sum + hours * weight
        }
    }

    public static func level(_ blocks: [Block]) -> Load {
        let h = hours(blocks)
        if h <= 0 { return .free }
        if h < 1.5 { return .light }
        if h < 3.5 { return .moderate }
        return .heavy
    }
}

public struct QuickSlot: Sendable, Equatable {
    public let name: String
    public let minutes: Int
    public let flexible: Bool
    public let maxMinutes: Int?
    public let energy: Energy?

    public init(name: String, minutes: Int, flexible: Bool = false, maxMinutes: Int? = nil, energy: Energy? = nil) {
        self.name = name
        self.minutes = minutes
        self.flexible = flexible
        self.maxMinutes = maxMinutes
        self.energy = energy
    }
}

public struct GapSuggestion: Sendable, Equatable, Identifiable {
    public let slot: QuickSlot
    public let start: Date
    public let end: Date

    public var id: String { "\(slot.name)@\(start.timeIntervalSince1970)" }
    public var minutes: Int { Int(end.timeIntervalSince(start) / 60) }
}

public enum GapSuggestions {
    public static func forDay(
        _ day: Date,
        now: Date,
        busy: [Block],
        slots: [QuickSlot],
        curve: EnergyCurve = .standard,
        dayStartHour: Int = 8,
        dayEndHour: Int = 21,
        max: Int = 3,
        calendar cal: Calendar = .current
    ) -> [GapSuggestion] {
        let dayStart = cal.startOfDay(for: day)
        guard !slots.isEmpty, dayStart >= cal.startOfDay(for: now) else { return [] }
        let buffer: TimeInterval = 300
        let rounded = Date(timeIntervalSince1970: (now.timeIntervalSince1970 / 300).rounded(.up) * 300)
        var cursor = Swift.max(dayStart.addingTimeInterval(Double(dayStartHour) * 3600), cal.isDate(day, inSameDayAs: now) ? rounded : dayStart)
        let close = dayStart.addingTimeInterval(Double(dayEndHour) * 3600)
        var free: [(Date, Date)] = []
        for b in busy.filter({ $0.end > $0.start && $0.end > cursor && $0.start < close }).sorted(by: { $0.start < $1.start }) {
            if b.start > cursor { free.append((cursor, b.start)) }
            if b.end > cursor { cursor = b.end }
        }
        if cursor < close { free.append((cursor, close)) }

        var left = slots.filter { s in !busy.contains { $0.title.caseInsensitiveCompare(s.name) == .orderedSame } }
        var out: [GapSuggestion] = []
        for (from, to) in free {
            if out.count >= max || left.isEmpty { break }
            let room = Int((to.timeIntervalSince(from) - 2 * buffer) / 60)
            let level = curve.level(at: cal.component(.hour, from: from)).rawValue
            let ranked = left.filter { $0.minutes <= room }
                .map { ($0, $0.energy.map { abs($0.rawValue - level) } ?? 0) }
                .filter { $0.1 <= 1 }
            guard let pick = ranked.min(by: { $0.1 < $1.1 })?.0 else { continue }
            let length = pick.flexible ? Swift.max(pick.minutes, Swift.min(room, pick.maxMinutes ?? Swift.max(pick.minutes, 120)) / 5 * 5) : pick.minutes
            let start = from.addingTimeInterval(buffer)
            out.append(GapSuggestion(slot: pick, start: start, end: start.addingTimeInterval(Double(length) * 60)))
            left.removeAll { $0 == pick }
        }
        return out
    }
}
