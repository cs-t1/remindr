import Foundation

public struct Block: Sendable {
    public let title: String
    public let start: Date
    public let end: Date
    public let energy: Energy?

    public init(title: String, start: Date, end: Date, energy: Energy? = nil) {
        self.title = title
        self.start = start
        self.end = end
        self.energy = energy
    }
}

public enum DayChecks {
    public static func overload(day: Date, blocks: [Block], curve: EnergyCurve = .standard, maxHours: Double = 6, calendar cal: Calendar = .current) -> [String] {
        let today = blocks.filter { cal.isDate($0.start, inSameDayAs: day) && $0.end > $0.start }.sorted { $0.start < $1.start }
        guard !today.isEmpty else { return [] }
        let hm = DateFormatter()
        hm.calendar = cal
        hm.timeZone = cal.timeZone
        hm.dateFormat = "HH:mm"
        var out: [String] = []

        let booked = mergedMinutes(today) / 60
        if booked > maxHours {
            out.append(String(format: "%.1f h booked today, more than your %.0f h comfort limit", locale: Locale(identifier: "en_US_POSIX"), booked, maxHours))
        }

        let start = cal.startOfDay(for: day)
        let lunchFrom = start.addingTimeInterval(11.5 * 3600)
        let lunchTo = start.addingTimeInterval(14.5 * 3600)
        if today.contains(where: { $0.start < lunchTo && $0.end > lunchFrom }) && !hasFreeWindow(today, from: lunchFrom, to: lunchTo, minutes: 30) {
            out.append("No 30-minute lunch break between 11:30 and 14:30")
        }

        var runStart: Date?
        var runEnd: Date?
        for b in today {
            if let re = runEnd, b.start.timeIntervalSince(re) < 600 {
                if b.end > re { runEnd = b.end }
            } else {
                runStart = b.start
                runEnd = b.end
            }
            if let rs = runStart, let re = runEnd, re.timeIntervalSince(rs) >= 3 * 3600 {
                out.append("3 h or more back-to-back from \(hm.string(from: rs)) with no 10-minute break")
                break
            }
        }

        for b in today.filter({ $0.energy == .high && curve.at(cal.component(.hour, from: $0.start)) < 1.7 }).prefix(2) {
            out.append("\(b.title) at \(hm.string(from: b.start)) sits in your energy dip")
        }
        return out
    }

    private static func mergedMinutes(_ blocks: [Block]) -> Double {
        var total = 0.0
        var cur: (Date, Date)?
        for b in blocks.sorted(by: { $0.start < $1.start }) {
            if let c = cur, b.start <= c.1 {
                cur = (c.0, max(c.1, b.end))
            } else {
                if let c = cur { total += c.1.timeIntervalSince(c.0) / 60 }
                cur = (b.start, b.end)
            }
        }
        if let c = cur { total += c.1.timeIntervalSince(c.0) / 60 }
        return total
    }

    private static func hasFreeWindow(_ blocks: [Block], from: Date, to: Date, minutes: Double) -> Bool {
        var cursor = from
        for b in blocks.sorted(by: { $0.start < $1.start }) {
            if b.end <= cursor { continue }
            if b.start >= to { break }
            if min(b.start, to).timeIntervalSince(cursor) / 60 >= minutes { return true }
            cursor = max(cursor, b.end)
        }
        return to.timeIntervalSince(cursor) / 60 >= minutes
    }
}
