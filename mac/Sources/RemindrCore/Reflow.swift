import Foundation

public struct Span: Equatable, Hashable, Sendable {
    public let start: Int
    public let end: Int
    public init(_ start: Int, _ end: Int) { self.start = start; self.end = end }
    public var length: Int { end - start }
    public func overlaps(_ o: Span) -> Bool { start < o.end && o.start < end }
}

public enum Flex: String, CaseIterable, Sendable { case fixed, flexible, free, background, attached }

public struct Limits: Equatable, Sendable {
    public var window: Span?
    public var maxShift: Int?
    public var minLength: Int
    public init(window: Span? = nil, maxShift: Int? = nil, minLength: Int = Reflow.minLength) {
        self.window = window; self.maxShift = maxShift; self.minLength = minLength
    }
}

public struct Slot: Equatable, Sendable {
    public let id: Int
    public let span: Span
    public let flex: Flex
    public let limits: Limits
    public init(id: Int, span: Span, flex: Flex, limits: Limits = Limits()) {
        self.id = id; self.span = span; self.flex = flex; self.limits = limits
    }
    public init(id: Int, span: Span, movable: Bool) { self.init(id: id, span: span, flex: movable ? .free : .fixed) }
    public var movable: Bool { flex != .fixed }
}

public enum Refusal: Sendable { case wall, outOfDay, window, drift, attached }

public enum Limit: Sendable { case day, windowStart, windowEnd, drift, minLength }

public struct ReflowResult: Sendable {
    public let placed: [Int: Span]
    public let order: [Int]
    public let blocker: Int?
    public let refusal: Refusal?
    public var ok: Bool { blocker == nil }
}

public enum Reflow {
    public static let day = 24 * 60
    public static let step = 15
    public static let minLength = 15

    public static func snap(_ minutes: Double, step: Int = Reflow.step) -> Int {
        let m = Int(minutes.rounded())
        return Int((Double(m + step / 2) / Double(step)).rounded(.down)) * step
    }

    public static func clamp(_ slot: Slot, _ target: Span, moving: Bool, dayStart: Int = 0, dayEnd: Int = Reflow.day) -> (Span, Limit?) {
        var s = target.start, e = target.end
        var hit: Limit?
        let l = slot.limits
        let min = Swift.max(minLength, slot.flex == .flexible ? l.minLength : minLength)
        if !moving && e - s < min {
            if s != slot.span.start { s = e - min } else { e = s + min }
            hit = .minLength
        }
        var bounds: [(Int, Int, Limit?)] = [(dayStart, dayEnd, .day)]
        if let w = l.window { bounds.append((w.start, w.end, nil)) }
        if let d = l.maxShift { bounds.append((slot.span.start - d, slot.span.end + d, .drift)) }
        for (lo, hi, kind) in bounds {
            if s < lo { if moving { e += lo - s }; s = lo; hit = kind ?? .windowStart }
            if e > hi { if moving { s -= e - hi }; e = hi; hit = kind ?? .windowEnd }
        }
        if e - s < minLength { return (slot.span, hit) }
        return (Span(s, e), hit)
    }

    private static func fits(_ x: Slot, _ span: Span) -> Refusal? {
        if let w = x.limits.window, span.start < w.start || span.end > w.end { return .window }
        if let d = x.limits.maxShift, span.start < x.span.start - d || span.end > x.span.end + d { return .drift }
        return nil
    }

    public static func apply(_ slots: [Slot], id: Int, target: Span, dayStart: Int = 0, dayEnd: Int = Reflow.day) -> ReflowResult {
        if target.start < dayStart || target.end > dayEnd || target.length < minLength {
            return ReflowResult(placed: [:], order: [], blocker: id, refusal: .outOfDay)
        }
        let walls = slots.filter { !$0.movable && $0.id != id }
        if let w = walls.first(where: { $0.span.overlaps(target) }) {
            return ReflowResult(placed: [:], order: [], blocker: w.id, refusal: .wall)
        }
        var placed: [Int: Span] = [id: target]
        var order = [id]
        func done(_ blocker: Int?, _ r: Refusal?) -> ReflowResult { ReflowResult(placed: placed, order: order, blocker: blocker, refusal: r) }
        let others = slots.filter { $0.movable && $0.id != id }
        let mid = target.start + target.end

        var cursor = target.end
        for x in others.filter({ $0.span.start + $0.span.end >= mid }).sorted(by: { ($0.span.start, $0.span.end) < ($1.span.start, $1.span.end) }) {
            if x.span.start >= cursor { break }
            let min = Swift.max(x.limits.minLength, minLength)
            let span: Span
            if x.flex == .flexible && x.span.end - cursor >= min {
                span = Span(cursor, x.span.end)
            } else {
                let len = x.flex == .flexible ? Swift.min(min, x.span.length) : x.span.length
                var s = cursor
                while let w = walls.first(where: { $0.span.overlaps(Span(s, s + len)) }) { s = w.span.end }
                span = Span(s, s + len)
            }
            if span.end > dayEnd { return done(x.id, .outOfDay) }
            if let r = fits(x, span) { return done(x.id, r) }
            placed[x.id] = span
            order.append(x.id)
            cursor = span.end
        }

        cursor = target.start
        for x in others.filter({ $0.span.start + $0.span.end < mid }).sorted(by: { ($0.span.end, $0.span.start) > ($1.span.end, $1.span.start) }) {
            if x.span.end <= cursor { break }
            let min = Swift.max(x.limits.minLength, minLength)
            let span: Span
            if x.flex == .flexible && cursor - x.span.start >= min {
                span = Span(x.span.start, cursor)
            } else {
                let len = x.flex == .flexible ? Swift.min(min, x.span.length) : x.span.length
                var e = cursor
                while let w = walls.first(where: { $0.span.overlaps(Span(e - len, e)) }) { e = w.span.start }
                span = Span(e - len, e)
            }
            if span.start < dayStart { return done(x.id, .outOfDay) }
            if let r = fits(x, span) { return done(x.id, r) }
            placed[x.id] = span
            order.append(x.id)
            cursor = span.start
        }
        return done(nil, nil)
    }
}

public struct GroupTag: Equatable, Sendable {
    public let id: String
    public let secondary: Bool
    public init(id: String, secondary: Bool) { self.id = id; self.secondary = secondary }
}

public enum GroupMarker {
    private static let regex = try! NSRegularExpression(pattern: "^\\[group: ([a-z0-9][a-z0-9-]{0,40})( secondary)?\\]\\s*\\n?", options: [.caseInsensitive, .anchorsMatchLines])

    public static func read(_ description: String?) -> GroupTag? {
        guard let d = description, let m = regex.firstMatch(in: d, range: NSRange(d.startIndex..., in: d)),
              let r = Range(m.range(at: 1), in: d) else { return nil }
        return GroupTag(id: d[r].lowercased(), secondary: m.range(at: 2).location != NSNotFound)
    }

    public static func write(_ description: String?, _ tag: GroupTag?) -> String {
        let d = description ?? ""
        let stripped = regex.stringByReplacingMatches(in: d, range: NSRange(d.startIndex..., in: d), withTemplate: "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard let tag else { return stripped }
        let marker = "[group: \(tag.id)\(tag.secondary ? " secondary" : "")]"
        return stripped.isEmpty ? marker : "\(marker)\n\(stripped)"
    }

    public static func newId() -> String {
        let a = Array("abcdefghjkmnpqrstuvwxyz23456789")
        return "g" + String((0..<6).map { _ in a.randomElement()! })
    }
}

public enum FlexMarker {
    private static let regex = try! NSRegularExpression(pattern: "^\\[flex: (fixed|flexible|free|background)\\]\\s*\\n?", options: [.caseInsensitive, .anchorsMatchLines])

    public static func read(_ description: String?) -> Flex? {
        guard let d = description, let m = regex.firstMatch(in: d, range: NSRange(d.startIndex..., in: d)),
              let r = Range(m.range(at: 1), in: d) else { return nil }
        return Flex(rawValue: d[r].lowercased())
    }

    public static func write(_ description: String?, _ flex: Flex?) -> String {
        let d = description ?? ""
        let stripped = regex.stringByReplacingMatches(in: d, range: NSRange(d.startIndex..., in: d), withTemplate: "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard let flex else { return stripped }
        let marker = "[flex: \(flex.rawValue)]"
        return stripped.isEmpty ? marker : "\(marker)\n\(stripped)"
    }
}

public struct FlexRule: Equatable, Sendable {
    public let flex: Flex
    public let limits: Limits
    public let why: String
    public let locked: Bool
    public init(_ flex: Flex, _ limits: Limits = Limits(), _ why: String, locked: Bool = false) {
        self.flex = flex; self.limits = limits; self.why = why; self.locked = locked
    }
}

public enum FlexRules {
    private struct TitleRule { let pattern: NSRegularExpression; let what: String; let window: Span; let minLength: Int }
    private static func t(_ h: Int, _ m: Int = 0) -> Int { h * 60 + m }
    private static func rx(_ s: String) -> NSRegularExpression { try! NSRegularExpression(pattern: s, options: .caseInsensitive) }
    private static let titles = [
        TitleRule(pattern: rx("breakfast|petit[- ]?d[ée]j"), what: "a meal", window: Span(t(6), t(10, 30)), minLength: 15),
        TitleRule(pattern: rx("lunch|d[ée]jeuner|\\bd[ée]j\\b"), what: "a meal", window: Span(t(11, 30), t(14, 30)), minLength: 30),
        TitleRule(pattern: rx("dinner|d[îi]ner|souper"), what: "a meal", window: Span(t(18, 30), t(21, 30)), minLength: 30),
        TitleRule(pattern: rx("\\bnap\\b|sieste"), what: "a nap", window: Span(t(12), t(17)), minLength: 15),
        TitleRule(pattern: rx("sleep|bedtime|\\bbed\\b|coucher|dodo|wind[- ]?down"), what: "sleep", window: Span(t(20, 30), Reflow.day + t(12)), minLength: 15),
    ]

    private static func clock(_ m: Int) -> String { String(format: "%02d:%02d", m / 60 % 24, m % 60) }

    public static func isBackground(_ description: String?) -> Bool { FlexMarker.read(description) == .background }

    public static func describe(_ rule: FlexRule) -> String {
        switch rule.flex {
        case .fixed: return "Fixed: \(rule.why)"
        case .free: return "Free: \(rule.why)"
        case .background: return "Behind: \(rule.why)"
        case .attached: return "Attached: \(rule.why)"
        case .flexible:
            var s = "Flexible"
            if let w = rule.limits.window { s += " between \(clock(w.start)) and \(clock(w.end))" }
            if let d = rule.limits.maxShift { s += ", within \(d % 60 == 0 ? "\(d / 60) h" : "\(d) min") of its time" }
            return s + ", at least \(rule.limits.minLength) min (\(rule.why))"
        }
    }

    public static func classify(
        title: String, description: String?, start: Date, end: Date, now: Date,
        recurring: Bool, withPeople: Bool, call: Bool, readOnly: Bool, overnight: Bool = false, calendar: Calendar = .current
    ) -> FlexRule {
        if isBackground(description) { return FlexRule(.background, Limits(), "it's tagged background, so other blocks can sit on top of it") }
        if readOnly { return FlexRule(.fixed, Limits(), "it's in a read-only calendar", locked: true) }
        if withPeople { return FlexRule(.fixed, Limits(), "it involves other people", locked: true) }
        let dayStart = calendar.startOfDay(for: start)
        if end > calendar.date(byAdding: .day, value: 1, to: dayStart)! && (!overnight || end.timeIntervalSince(start) >= 86400) {
            return FlexRule(.fixed, Limits(), "it spans more than one day", locked: true)
        }
        if GroupMarker.read(description)?.secondary == true { return FlexRule(.attached, Limits(), "it's part of a group and moves with its main block") }
        let length = Int(end.timeIntervalSince(start) / 60)
        let range = NSRange(title.startIndex..., in: title)
        let byTitle = titles.first { $0.pattern.firstMatch(in: title, range: range) != nil }
        let titleLimits = byTitle.map { Limits(window: $0.window, minLength: Swift.max(Reflow.minLength, Swift.min($0.minLength, length))) }
        let flexibleLimits = titleLimits ?? Limits(maxShift: 60, minLength: Swift.min(Swift.max(Reflow.minLength, length / 2 / Reflow.step * Reflow.step), Swift.max(Reflow.minLength, length)))
        switch FlexMarker.read(description) {
        case .fixed: return FlexRule(.fixed, Limits(), "you marked it fixed")
        case .flexible: return FlexRule(.flexible, flexibleLimits, "you marked it flexible")
        case .free: return FlexRule(.free, Limits(), "you marked it free")
        case .background, .attached, nil: break
        }
        if end <= now { return FlexRule(.fixed, Limits(), "it already happened") }
        if start <= now { return FlexRule(.fixed, Limits(), "it's happening now") }
        if let byTitle, let titleLimits { return FlexRule(.flexible, titleLimits, "it's \(byTitle.what)") }
        if call { return FlexRule(.fixed, Limits(), "it's a call") }
        if recurring { return FlexRule(.fixed, Limits(), "it repeats") }
        return FlexRule(.free, Limits(), "goes wherever there's room")
    }
}
