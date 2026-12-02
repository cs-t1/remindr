import Foundation

public struct TaskTag: Equatable, Sendable {
    public let uid: String
    public let auto: Bool
    public init(uid: String, auto: Bool) { self.uid = uid; self.auto = auto }
}

public enum TaskMarker {
    private static let regex = try! NSRegularExpression(pattern: "^\\[task: ([^\\]\\s]+)( auto)?\\]\\s*\\n?", options: [.caseInsensitive, .anchorsMatchLines])

    public static func read(_ description: String?) -> TaskTag? {
        guard let d = description, let m = regex.firstMatch(in: d, range: NSRange(d.startIndex..., in: d)),
              let r = Range(m.range(at: 1), in: d) else { return nil }
        return TaskTag(uid: String(d[r]), auto: m.range(at: 2).location != NSNotFound)
    }

    public static func write(_ description: String?, _ tag: TaskTag?) -> String {
        let d = description ?? ""
        let stripped = regex.stringByReplacingMatches(in: d, range: NSRange(d.startIndex..., in: d), withTemplate: "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard let tag else { return stripped }
        let marker = "[task: \(tag.uid)\(tag.auto ? " auto" : "")]"
        return stripped.isEmpty ? marker : "\(marker)\n\(stripped)"
    }
}

public enum LengthMarker {
    private static let regex = try! NSRegularExpression(pattern: "^\\[length: (?:(\\d+)h)?(\\d+)?m?\\]\\s*\\n?", options: [.caseInsensitive, .anchorsMatchLines])

    public static func read(_ notes: String?) -> Int? {
        guard let d = notes, let m = regex.firstMatch(in: d, range: NSRange(d.startIndex..., in: d)) else { return nil }
        func group(_ i: Int) -> Int { Range(m.range(at: i), in: d).flatMap { Int(d[$0]) } ?? 0 }
        let minutes = group(1) * 60 + group(2)
        return minutes > 0 ? minutes : nil
    }

    public static func write(_ notes: String?, _ minutes: Int?) -> String {
        let d = notes ?? ""
        let stripped = regex.stringByReplacingMatches(in: d, range: NSRange(d.startIndex..., in: d), withTemplate: "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard let minutes else { return stripped }
        let label = minutes >= 60 ? "\(minutes / 60)h\(minutes % 60 == 0 ? "" : "\(minutes % 60)")" : "\(minutes)m"
        let marker = "[length: \(label)]"
        return stripped.isEmpty ? marker : "\(marker)\n\(stripped)"
    }
}

public struct TaskSpec: Sendable {
    public let id: String
    public let length: Int
    public let deadline: Int?
    public let priority: Int
    public init(id: String, length: Int, deadline: Int? = nil, priority: Int = 0) {
        self.id = id; self.length = length; self.deadline = deadline; self.priority = priority
    }
}

public struct TaskPlan: Sendable {
    public let placed: [String: Span]
    public let late: Set<String>
}

public enum TaskPlanner {
    private static func rank(_ p: Int) -> Int { (1...9).contains(p) ? p : 10 }
    private static func up(_ m: Int) -> Int { (m + Reflow.step - 1) / Reflow.step * Reflow.step }

    public static func plan(_ tasks: [TaskSpec], busy: [Span], from: Int, windows: [Span]) -> TaskPlan {
        var taken = busy
        var placed: [String: Span] = [:]
        var late: Set<String> = []
        let start = up(from)
        func first(_ t: TaskSpec, _ until: Int?) -> Span? {
            for w in windows {
                var cursor = max(w.start, start)
                let end = until.map { min(w.end, $0) } ?? w.end
                while cursor + t.length <= end {
                    let slot = Span(cursor, cursor + t.length)
                    guard let clash = taken.filter({ $0.overlaps(slot) }).map(\.end).max() else { return slot }
                    cursor = up(clash)
                }
            }
            return nil
        }
        let order = tasks.sorted { a, b in
            (a.deadline ?? Int.max, rank(a.priority), -a.length) < (b.deadline ?? Int.max, rank(b.priority), -b.length)
        }
        for t in order {
            if let slot = first(t, t.deadline) {
                placed[t.id] = slot
                taken.append(slot)
            } else if let slot = first(t, nil) {
                placed[t.id] = slot
                taken.append(slot)
                late.insert(t.id)
            } else {
                late.insert(t.id)
            }
        }
        return TaskPlan(placed: placed, late: late)
    }

    public static func windows(days: Int, dayStart: Int, dayEnd: Int) -> [Span] {
        (0..<days).map { Span($0 * Reflow.day + dayStart, $0 * Reflow.day + dayEnd) }
    }
}
