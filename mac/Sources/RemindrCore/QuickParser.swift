import Foundation

public enum EntryKind: Sendable { case event, reminder, note }

public enum Repeat: String, CaseIterable, Sendable {
    case none, daily, weekdays, weekly, monthly, yearly

    public var label: String {
        switch self {
        case .none: "Never"
        case .daily: "Every day"
        case .weekdays: "Weekdays"
        case .weekly: "Every week"
        case .monthly: "Every month"
        case .yearly: "Every year"
        }
    }
}

public struct ParsedEntry: Sendable, Equatable {
    public var kind: EntryKind
    public var title: String
    public var start: Date?
    public var end: Date?
    public var allDay = false
    public var location: String?
    public var energy: Energy?
    public var repeatRule: Repeat = .none
    public var tags: [String] = []
    public var durationMinutes: Int?
}

public struct QuickParser {
    private let dayFirst: Bool
    private let cal: Calendar

    public init(dayFirst: Bool = true, calendar: Calendar = .current) {
        self.dayFirst = dayFirst
        self.cal = calendar
    }

    private final class Work {
        var text: String
        init(_ text: String) { self.text = text }

        func take(_ pattern: String, _ options: NSRegularExpression.Options = [.caseInsensitive]) -> [String]? {
            guard let re = try? NSRegularExpression(pattern: pattern, options: options) else { return nil }
            let ns = text as NSString
            guard let m = re.firstMatch(in: text, range: NSRange(location: 0, length: ns.length)) else { return nil }
            let groups = (0..<m.numberOfRanges).map { i -> String in
                let r = m.range(at: i)
                return r.location == NSNotFound ? "" : ns.substring(with: r)
            }
            let removed = ns.replacingCharacters(in: m.range, with: "")
            text = " " + removed.replacingOccurrences(of: #"\s{2,}"#, with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces) + " "
            return groups
        }
    }

    private static let weekdayPattern = "mon(?:day)?|tue(?:s|sday)?|wed(?:nesday)?|thu(?:rs|rsday)?|fri(?:day)?|sat(?:urday)?|sun(?:day)?"
    private static let monthPattern = "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t|tember)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private static let timePattern = #"(\d{1,2})(?::(\d{2})|h(\d{2})?)?\s*(am|pm)?"#

    private struct Clock { var hour: Int; var minute: Int }

    public func parse(_ input: String, now: Date = Date()) -> ParsedEntry {
        let w = Work(" \(input.trimmingCharacters(in: .whitespaces)) ")
        var kind: EntryKind?
        if w.take(#"^\s*(remind me to|remind me|todo:?|task:?|/r)\s+"#) != nil { kind = .reminder }
        if kind == nil, w.take(#"^\s*(note:?|/n)\s+"#) != nil { kind = .note }
        if kind == nil, w.take(#"^\s*(event:?|/e)\s+"#) != nil { kind = .event }
        w.text = " \(w.text) "

        let energy = parseEnergy(w)
        var tags: [String] = []
        while let g = w.take(#"(?<=\s)#([\p{L}\d_-]+)"#, []) { tags.append(g[1]) }
        let (repeatRule, repeatDay) = parseRepeat(w)
        let duration = parseDuration(w)

        let today = cal.startOfDay(for: now)
        var time: Clock?
        var endTime: Clock?
        let relative = parseRelativeTime(w, now)
        if relative == nil {
            if let (s, e) = parseRange(w) { time = s; endTime = e }
            if time == nil { time = parseTime(w) }
        }
        let date = parseDate(w, today) ?? repeatDay.map { nextWeekday(today, $0, includeToday: true) }
        if time == nil && relative == nil { time = parseDayPart(w) }

        let location = w.take(#"(?:\s(?:at|@|in)\s+|\s@)([^@]+?)\s*$"#)?[1].trimmingCharacters(in: .whitespaces)
        var title = w.text.replacingOccurrences(of: #"\s(on|at|from|for|by)\s*$"#, with: "", options: [.regularExpression, .caseInsensitive])
            .trimmingCharacters(in: CharacterSet(charactersIn: " ,-"))
        title = title.prefix(1).uppercased() + title.dropFirst()

        var start: Date?
        var allDay = false
        if let relative {
            start = relative
        } else if let t = time {
            if let date {
                start = at(date, t)
            } else {
                let candidate = at(today, t)
                start = candidate > now ? candidate : add(.day, 1, candidate)
            }
        } else if let date {
            start = date
            allDay = true
        }

        let resolved = kind ?? (start != nil ? .event : .reminder)
        var end: Date?
        if let s = start, resolved == .event {
            if allDay {
                end = add(.day, 1, s)
            } else if let e = endTime {
                let candidate = at(cal.startOfDay(for: s), e)
                end = candidate > s ? candidate : add(.day, 1, candidate)
            } else {
                end = add(.minute, duration ?? 60, s)
            }
        }
        var minutes = duration
        if minutes == nil, let s = start, let e = end, !allDay { minutes = Int(e.timeIntervalSince(s) / 60) }

        return ParsedEntry(
            kind: resolved,
            title: title.isEmpty ? input.trimmingCharacters(in: .whitespaces) : title,
            start: start,
            end: end,
            allDay: allDay,
            location: (location?.isEmpty ?? true) ? nil : location,
            energy: energy,
            repeatRule: repeatRule,
            tags: tags,
            durationMinutes: minutes
        )
    }

    private func at(_ day: Date, _ c: Clock) -> Date {
        cal.date(bySettingHour: c.hour, minute: c.minute, second: 0, of: day)!
    }

    private func add(_ unit: Calendar.Component, _ n: Int, _ d: Date) -> Date {
        cal.date(byAdding: unit, value: n, to: d)!
    }

    private func parseEnergy(_ w: Work) -> Energy? {
        let g = w.take(#"(?<=\s)(?:!|energy[:=]\s*)(low|lo|l|medium|med|m|high|hi|h)\b"#) ?? w.take("(🪫|🔋|⚡)", [])
        guard let g else { return nil }
        switch g[1].lowercased() {
        case "low", "lo", "l", "🪫": return .low
        case "medium", "med", "m", "🔋": return .medium
        default: return .high
        }
    }

    private func parseRepeat(_ w: Work) -> (Repeat, Int?) {
        if w.take(#"\s(every\s+weekday|weekdays|every\s+work\s*day)\b"#) != nil { return (.weekdays, nil) }
        if w.take(#"\s(every\s+day|daily)\b"#) != nil { return (.daily, nil) }
        if let g = w.take(#"\severy\s+("# + Self.weekdayPattern + #")\b"#) { return (.weekly, weekday(g[1])) }
        if w.take(#"\s(every\s+week|weekly)\b"#) != nil { return (.weekly, nil) }
        if w.take(#"\s(every\s+month|monthly)\b"#) != nil { return (.monthly, nil) }
        if w.take(#"\s(every\s+year|yearly|annually)\b"#) != nil { return (.yearly, nil) }
        return (.none, nil)
    }

    private func parseDuration(_ w: Work) -> Int? {
        guard let g = w.take(#"\sfor\s+(\d+(?:[.,]\d+)?)\s*(h|hr|hrs|hours?|m|min|mins|minutes?)\b"#),
              let n = Double(g[1].replacingOccurrences(of: ",", with: ".")) else { return nil }
        return g[2].lowercased().hasPrefix("h") ? Int(n * 60) : Int(n)
    }

    private func parseRelativeTime(_ w: Work, _ now: Date) -> Date? {
        guard let g = w.take(#"\sin\s+(\d+|an?|one)\s*(minutes?|mins?|m|hours?|hrs?|h)\b"#) else { return nil }
        let n = Int(g[1]) ?? 1
        return g[2].lowercased().hasPrefix("h") ? add(.hour, n, now) : add(.minute, n, now)
    }

    private func parseRange(_ w: Work) -> (Clock, Clock)? {
        let t = Self.timePattern
        guard let g = w.take(#"\s(?:from\s+)?"# + t + #"\s*(?:-|–|to|until)\s*"# + t + #"(?=\s)"#) else { return nil }
        let endMer = g[8].isEmpty ? nil : g[8]
        let startMer = g[4].isEmpty ? (endMer.flatMap { (Int(g[1]) ?? 0) <= (Int(g[5]) ?? 0) ? $0 : nil }) : g[4]
        guard let s = toClock(g[1], g[2].isEmpty ? g[3] : g[2], startMer),
              let e = toClock(g[5], g[6].isEmpty ? g[7] : g[6], endMer) else { return nil }
        return (s, e)
    }

    private func parseTime(_ w: Work) -> Clock? {
        if w.take(#"\s(?:at\s+)?(noon|midday)\b"#) != nil { return Clock(hour: 12, minute: 0) }
        if w.take(#"\s(?:at\s+)?midnight\b"#) != nil { return Clock(hour: 23, minute: 59) }
        if let g = w.take(#"\s(?:at\s+|@\s*)?(\d{1,2})(?::(\d{2})|h(\d{2})?)?\s*(am|pm|a\.m\.|p\.m\.)(?=[\s,.]|$)"#) {
            return toClock(g[1], g[2].isEmpty ? g[3] : g[2], g[4])
        }
        if let g = w.take(#"\s(?:at\s+|@\s*)?(\d{1,2})(?::(\d{2})|h(\d{2})?)(?=[\s,.]|$)"#) {
            return toClock(g[1], g[2].isEmpty ? g[3] : g[2], nil)
        }
        if let g = w.take(#"\sat\s+(\d{1,2})(?=[\s,.]|$)"#), let h = Int(g[1]) {
            let hour = (1...7).contains(h) ? h + 12 : h
            return (0...23).contains(hour) ? Clock(hour: hour, minute: 0) : nil
        }
        return nil
    }

    private func parseDayPart(_ w: Work) -> Clock? {
        guard let g = w.take(#"\s(?:this\s+|in\s+the\s+)?(morning|afternoon|evening|tonight|lunch(?:time)?)\b"#) else { return nil }
        switch g[1].lowercased() {
        case "morning": return Clock(hour: 9, minute: 0)
        case "afternoon": return Clock(hour: 14, minute: 0)
        case "evening": return Clock(hour: 19, minute: 0)
        case "tonight": return Clock(hour: 20, minute: 0)
        default: return Clock(hour: 12, minute: 30)
        }
    }

    private func parseDate(_ w: Work, _ today: Date) -> Date? {
        if w.take(#"\s(?:the\s+)?day\s+after\s+tomorrow\b"#) != nil { return add(.day, 2, today) }
        if let g = w.take(#"\s(today|tonight)\b"#) {
            if g[1].lowercased() == "tonight" { w.text += " tonight" }
            return today
        }
        if w.take(#"\s(tomorrow|tmrw|tmr|tom)\b"#) != nil { return add(.day, 1, today) }
        if let g = w.take(#"\sin\s+(\d+|a|one)\s+(days?|weeks?|months?)\b"#) {
            let n = Int(g[1]) ?? 1
            switch g[2].lowercased().first {
            case "d": return add(.day, n, today)
            case "w": return add(.day, 7 * n, today)
            default: return add(.month, n, today)
            }
        }
        if w.take(#"\snext\s+week\b"#) != nil { return nextWeekday(today, 2, includeToday: false) }
        if let g = w.take(#"\s(\d{4})-(\d{2})-(\d{2})\b"#, []) {
            return makeDate(Int(g[1])!, Int(g[2])!, Int(g[3])!)
        }
        if let g = w.take(#"\s(?:on\s+)?(\d{1,2})[/.](\d{1,2})(?:[/.](\d{2,4}))?(?=[\s,]|$)"#, []) {
            let a = Int(g[1])!, b = Int(g[2])!
            let (day, month) = dayFirst ? (a, b) : (b, a)
            let year = Int(g[3]).map { $0 < 100 ? 2000 + $0 : $0 }
            return resolveDayMonth(today, day, month, year)
        }
        let m = Self.monthPattern
        if let g = w.take(#"\s(?:on\s+)?(?:the\s+)?(\d{1,2})(?:st|nd|rd|th)?\s+(?:of\s+)?("# + m + #")\.?(?:\s+(\d{4}))?\b"#) {
            return resolveDayMonth(today, Int(g[1])!, month(g[2]), Int(g[3]))
        }
        if let g = w.take(#"\s(?:on\s+)?("# + m + #")\.?\s+(\d{1,2})(?:st|nd|rd|th)?(?:,?\s+(\d{4}))?\b"#) {
            return resolveDayMonth(today, Int(g[2])!, month(g[1]), Int(g[3]))
        }
        if let g = w.take(#"\s(?:on\s+)?(?:(next|this)\s+)?("# + Self.weekdayPattern + #")\b"#) {
            let include = g[1].isEmpty || g[1].lowercased() == "this"
            return nextWeekday(today, weekday(g[2]), includeToday: include)
        }
        if let g = w.take(#"\son\s+the\s+(\d{1,2})(?:st|nd|rd|th)\b"#) {
            let d = Int(g[1])!
            let c = cal.dateComponents([.year, .month], from: today)
            if let thisMonth = resolveDayMonth(today, d, c.month!, nil) { return thisMonth }
            let next = add(.month, 1, today)
            return resolveDayMonth(next, d, cal.component(.month, from: next), nil)
        }
        return nil
    }

    private func makeDate(_ year: Int, _ month: Int, _ day: Int) -> Date? {
        guard let d = cal.date(from: DateComponents(year: year, month: month, day: day)) else { return nil }
        let c = cal.dateComponents([.year, .month, .day], from: d)
        return c.year == year && c.month == month && c.day == day ? d : nil
    }

    private func resolveDayMonth(_ today: Date, _ day: Int, _ month: Int, _ year: Int?) -> Date? {
        if let year { return makeDate(year, month, day) }
        let y = cal.component(.year, from: today)
        guard let thisYear = makeDate(y, month, day) else { return nil }
        return thisYear < today ? makeDate(y + 1, month, day) : thisYear
    }

    private func nextWeekday(_ today: Date, _ weekday: Int, includeToday: Bool) -> Date {
        let current = cal.component(.weekday, from: today)
        var diff = (weekday - current + 7) % 7
        if diff == 0 && !includeToday { diff = 7 }
        return add(.day, diff, today)
    }

    private func toClock(_ h: String, _ m: String?, _ meridiem: String?) -> Clock? {
        guard var hour = Int(h) else { return nil }
        let minute = m.flatMap { $0.isEmpty ? nil : Int($0) } ?? 0
        let mer = meridiem?.lowercased().replacingOccurrences(of: ".", with: "")
        if mer == "pm" && hour < 12 { hour += 12 }
        if mer == "am" && hour == 12 { hour = 0 }
        guard (0...23).contains(hour), (0...59).contains(minute) else { return nil }
        return Clock(hour: hour, minute: minute)
    }

    private func weekday(_ s: String) -> Int {
        switch s.lowercased().prefix(2) {
        case "mo": 2
        case "tu": 3
        case "we": 4
        case "th": 5
        case "fr": 6
        case "sa": 7
        default: 1
        }
    }

    private func month(_ s: String) -> Int {
        let names = ["jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"]
        return (names.firstIndex(of: String(s.lowercased().prefix(3))) ?? 0) + 1
    }
}
