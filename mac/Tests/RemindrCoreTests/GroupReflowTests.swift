import Foundation
import RemindrCore
import Testing

private func h(_ hour: Int, _ minute: Int = 0) -> Int { hour * 60 + minute }

private let errand = [
    Member(id: 1, span: Span(h(13, 30), h(14)), flex: .attached, group: "g1"),
    Member(id: 2, span: Span(h(14), h(15)), flex: .free, group: "g1"),
    Member(id: 3, span: Span(h(15), h(15, 30)), flex: .attached, group: "g1"),
]

@Test func movingTheErrandMovesItsTravel() {
    let p = GroupReflow.plan(errand, held: 2, edit: .move, delta: 60)
    #expect(p.ok)
    #expect(p.placed[1] == Span(h(14, 30), h(15)))
    #expect(p.placed[2] == Span(h(15), h(16)))
    #expect(p.placed[3] == Span(h(16), h(16, 30)))
}

@Test func resizingTheErrandKeepsTravelOnItsEdges() {
    let longer = GroupReflow.plan(errand, held: 2, edit: .end, delta: 30)
    #expect(longer.placed[1] == Span(h(13, 30), h(14)))
    #expect(longer.placed[2] == Span(h(14), h(15, 30)))
    #expect(longer.placed[3] == Span(h(15, 30), h(16)))
    let earlier = GroupReflow.plan(errand, held: 2, edit: .start, delta: -30)
    #expect(earlier.placed[1] == Span(h(13), h(13, 30)))
    #expect(earlier.placed[3] == Span(h(15), h(15, 30)))
}

@Test func draggingTravelMovesTheWholeGroupButCannotResizeIt() {
    let moved = GroupReflow.plan(errand, held: 1, edit: .move, delta: -30)
    #expect(moved.placed[2] == Span(h(13, 30), h(14, 30)))
    #expect(moved.lead == 2)
    let resized = GroupReflow.plan(errand, held: 3, edit: .end, delta: 30)
    #expect(!resized.ok)
    #expect(resized.refusal == .attached)
}

@Test func otherBlocksMakeRoomForTheWholeGroup() {
    let p = GroupReflow.plan(errand + [Member(id: 4, span: Span(h(16), h(17)), flex: .free)], held: 2, edit: .move, delta: 60)
    #expect(p.placed[4] == Span(h(16, 30), h(17, 30)))
}

@Test func aGroupIsPushedAsOneBlock() {
    let p = GroupReflow.plan(errand + [Member(id: 4, span: Span(h(12), h(13)), flex: .free)], held: 4, edit: .move, delta: 75)
    #expect(p.ok)
    #expect(p.placed[1] == Span(h(14, 15), h(14, 45)))
    #expect(p.placed[2] == Span(h(14, 45), h(15, 45)))
    #expect(p.placed[3] == Span(h(15, 45), h(16, 15)))
}

@Test func fixedBlocksStillBlockTheWholeGroup() {
    let p = GroupReflow.plan(errand + [Member(id: 4, span: Span(h(16), h(17)), flex: .fixed)], held: 2, edit: .move, delta: 60)
    #expect(!p.ok)
    #expect(p.blocker == 4)
}

@Test func groupMarkerRoundTrips() {
    let notes = GroupMarker.write("[energy: low]\nbring ID", GroupTag(id: "gabc23", secondary: true))
    #expect(GroupMarker.read(notes) == GroupTag(id: "gabc23", secondary: true))
    #expect(GroupMarker.write(notes, nil) == "[energy: low]\nbring ID")
}

@Test func aGroupJumpsPastLunchWhenLunchHasNowhereToGo() {
    let day = [
        Member(id: 1, span: Span(h(8, 10), h(8, 55)), flex: .attached, group: "g"),
        Member(id: 2, span: Span(h(9), h(10, 30)), flex: .free, group: "g"),
        Member(id: 3, span: Span(h(10, 45), h(11, 30)), flex: .attached, group: "g"),
        Member(id: 4, span: Span(h(12), h(13)), flex: .flexible, limits: Limits(window: Span(h(11, 30), h(14, 30)), minLength: 30)),
    ]
    #expect(!GroupReflow.plan(day, held: 2, edit: .move, delta: 180).ok)
    let r = GroupReflow.reach(day, held: 2, edit: .move, delta: 180)
    #expect(r.plan.ok)
    #expect(r.passed == 4)
    #expect(r.delta > 180)
    #expect(r.plan.placed[4]!.end <= r.plan.placed[1]!.start)
}

@Test func reachLeavesWorkingMovesAlone() {
    let r = GroupReflow.reach(errand, held: 2, edit: .move, delta: 60)
    #expect(r.delta == 60)
    #expect(r.passed == nil)
}

@Test func sleepThatEndsTomorrowCanMoveOnTheMac() {
    let cal = Calendar(identifier: .gregorian)
    let day = cal.date(from: DateComponents(year: 2026, month: 12, day: 3))!
    let start = cal.date(byAdding: .hour, value: 22, to: day)!
    let end = cal.date(byAdding: .hour, value: 31, to: day)!
    let now = cal.date(byAdding: .hour, value: 12, to: day)!
    let fixed = FlexRules.classify(title: "Sleep / wind down", description: nil, start: start, end: end, now: now, recurring: false, withPeople: false, call: false, readOnly: false, calendar: cal)
    #expect(fixed.flex == .fixed)
    let rule = FlexRules.classify(title: "Sleep / wind down", description: nil, start: start, end: end, now: now, recurring: false, withPeople: false, call: false, readOnly: false, overnight: true, calendar: cal)
    #expect(rule.flex == .flexible)
    let sleep = Member(id: 1, span: Span(h(22), h(31)), flex: rule.flex, limits: rule.limits)
    let breakfast = Member(id: 2, span: Span(h(31, 30), h(32)), flex: .fixed)
    let later = GroupReflow.reach([sleep, breakfast], held: 1, edit: .move, delta: 30, dayEnd: h(32))
    #expect(later.plan.ok)
    #expect(later.plan.placed[1] == Span(h(22, 30), h(31, 30)))
    #expect(!GroupReflow.plan([sleep, breakfast], held: 1, edit: .move, delta: 60, dayEnd: h(32)).ok)
}

@Test func aGroupJumpsPastLunchAndACallWhenNothingFitsBetween() {
    let day = [
        Member(id: 1, span: Span(h(9, 51), h(10, 51)), flex: .attached, group: "g"),
        Member(id: 2, span: Span(h(10, 51), h(12, 6)), flex: .free, group: "g"),
        Member(id: 3, span: Span(h(12, 9), h(13)), flex: .attached, group: "g"),
        Member(id: 4, span: Span(h(13), h(13, 30)), flex: .flexible, limits: Limits(window: Span(h(11, 30), h(14, 30)), minLength: 30)),
        Member(id: 5, span: Span(h(13, 30), h(14, 30)), flex: .free),
        Member(id: 6, span: Span(h(14, 30), h(15, 30)), flex: .fixed),
    ]
    #expect(GroupReflow.plan(day, held: 2, edit: .move, delta: 60).ok)
    #expect(!GroupReflow.plan(day, held: 2, edit: .move, delta: 75).ok)
    let r = GroupReflow.reach(day, held: 2, edit: .move, delta: 75)
    #expect(r.plan.ok)
    #expect(r.plan.placed[1]!.start >= h(15, 30))
    #expect(r.passed != nil)
}
