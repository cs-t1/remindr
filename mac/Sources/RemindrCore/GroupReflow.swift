import Foundation

public struct Member: Equatable, Sendable {
    public let id: Int
    public let span: Span
    public let flex: Flex
    public let limits: Limits
    public let group: String?
    public init(id: Int, span: Span, flex: Flex, limits: Limits = Limits(), group: String? = nil) {
        self.id = id; self.span = span; self.flex = flex; self.limits = limits; self.group = group
    }
}

public enum Edit: Sendable { case move, start, end }

public struct GroupPlan: Sendable {
    public let placed: [Int: Span]
    public let blocker: Int?
    public let refusal: Refusal?
    public let limit: Limit?
    public let lead: Int
    public var ok: Bool { blocker == nil }
}

public struct Reach: Sendable {
    public let plan: GroupPlan
    public let delta: Int
    public let passed: Int?
}

public enum GroupReflow {
    private static func shift(_ s: Span, _ by: Int) -> Span { Span(s.start + by, s.end + by) }

    private static func leadOf(_ members: [Member]) -> Member {
        members.filter { $0.flex != .attached }.max { $0.span.length < $1.span.length }
            ?? members.max { $0.span.length < $1.span.length }!
    }

    private static func union(_ spans: [Span]) -> Span {
        Span(spans.map(\.start).min()!, spans.map(\.end).max()!)
    }

    private static func follow(_ members: [Member], _ lead: Member, _ leadSpan: Span) -> [Int: Span] {
        var out: [Int: Span] = [:]
        for m in members {
            if m.id == lead.id { out[m.id] = leadSpan }
            else if m.span.start >= lead.span.end { out[m.id] = shift(m.span, leadSpan.end - lead.span.end) }
            else { out[m.id] = shift(m.span, leadSpan.start - lead.span.start) }
        }
        return out
    }

    public static func groupOf(_ members: [Member], _ id: Int) -> [Member] {
        guard let m = members.first(where: { $0.id == id }) else { return [] }
        guard let g = m.group else { return [m] }
        return members.filter { $0.group == g }
    }

    public static func plan(_ members: [Member], held: Int, edit: Edit, delta: Int, dayStart: Int = 0, dayEnd: Int = Reflow.day) -> GroupPlan {
        let heldMember = members.first { $0.id == held }!
        let own = groupOf(members, held)
        let lead = own.count > 1 ? leadOf(own) : heldMember
        if heldMember.flex == .attached && heldMember.id != lead.id && edit != .move {
            return GroupPlan(placed: follow(own, lead, lead.span), blocker: held, refusal: .attached, limit: nil, lead: lead.id)
        }
        let leadSlot = Slot(id: lead.id, span: lead.span, flex: lead.flex == .attached ? .free : lead.flex, limits: lead.limits)
        let raw: Span = switch edit {
        case .move: shift(lead.span, delta)
        case .start: Span(lead.span.start + delta, lead.span.end)
        case .end: Span(lead.span.start, lead.span.end + delta)
        }
        let (leadSpan, limit) = Reflow.clamp(leadSlot, raw, moving: edit == .move, dayStart: dayStart, dayEnd: dayEnd)
        let ownSpans = follow(own, lead, leadSpan)
        let target = union(Array(ownSpans.values))

        let ownIds = Set(own.map(\.id))
        var composites: [Int: [Member]] = [:]
        var slots: [Slot] = []
        var keys: [String] = []
        var groups: [String: [Member]] = [:]
        for m in members where !ownIds.contains(m.id) {
            let k = m.group ?? "#\(m.id)"
            if groups[k] == nil { keys.append(k) }
            groups[k, default: []].append(m)
        }
        for k in keys {
            let g = groups[k]!
            let l = g.count > 1 ? leadOf(g) : g[0]
            composites[l.id] = g
            if g.count == 1 {
                slots.append(Slot(id: l.id, span: l.span, flex: l.flex == .attached ? .free : l.flex, limits: l.limits))
            } else {
                let u = union(g.map(\.span))
                let window = l.limits.window.map { w in Span(w.start - (l.span.start - u.start), w.end + (u.end - l.span.end)) }
                slots.append(Slot(id: l.id, span: u, flex: l.flex == .fixed ? .fixed : .free, limits: Limits(window: window, maxShift: l.limits.maxShift)))
            }
        }
        slots.append(Slot(id: lead.id, span: union(own.map(\.span)), flex: leadSlot.flex))
        let r = Reflow.apply(slots, id: lead.id, target: target, dayStart: dayStart, dayEnd: dayEnd)
        if !r.ok { return GroupPlan(placed: ownSpans, blocker: r.blocker, refusal: r.refusal, limit: limit, lead: lead.id) }
        var placed = ownSpans
        for (id, span) in r.placed where id != lead.id {
            guard let g = composites[id] else { continue }
            if g.count == 1 {
                placed[id] = span
            } else {
                let by = span.start - union(g.map(\.span)).start
                for m in g { placed[m.id] = shift(m.span, by) }
            }
        }
        return GroupPlan(placed: placed, blocker: nil, refusal: nil, limit: limit, lead: lead.id)
    }

    public static func reach(_ members: [Member], held: Int, edit: Edit, delta: Int, dayStart: Int = 0, dayEnd: Int = Reflow.day) -> Reach {
        let p = plan(members, held: held, edit: edit, delta: delta, dayStart: dayStart, dayEnd: dayEnd)
        guard !p.ok, edit == .move, delta != 0, p.refusal != .attached else { return Reach(plan: p, delta: delta, passed: nil) }
        let dir = delta > 0 ? 1 : -1
        var last = p.placed[p.lead]
        for k in stride(from: Reflow.step, through: dayEnd - dayStart, by: Reflow.step) {
            let q = plan(members, held: held, edit: edit, delta: delta + dir * k, dayStart: dayStart, dayEnd: dayEnd)
            if q.ok { return Reach(plan: q, delta: delta + dir * k, passed: p.blocker) }
            if q.placed[q.lead] == last { break }
            last = q.placed[q.lead]
        }
        return Reach(plan: p, delta: delta, passed: nil)
    }
}
