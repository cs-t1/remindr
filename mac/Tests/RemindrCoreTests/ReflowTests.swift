import Foundation
import Testing
@testable import RemindrCore

private func h(_ hour: Int, _ minute: Int = 0) -> Int { hour * 60 + minute }
private func slot(_ id: Int, _ from: Int, _ to: Int, movable: Bool = true) -> Slot { Slot(id: id, span: Span(from, to), movable: movable) }
private func flexible(_ id: Int, _ from: Int, _ to: Int, window: Span? = nil, maxShift: Int? = nil, min: Int = 15) -> Slot {
    Slot(id: id, span: Span(from, to), flex: .flexible, limits: Limits(window: window, maxShift: maxShift, minLength: min))
}
private let day = [slot(1, h(9), h(10)), slot(2, h(10), h(11)), slot(3, h(11), h(11, 30)), slot(4, h(14), h(15))]

@Test func draggingDownSwapsWithTheNeighbourAndPushesTheRest() {
    let r = Reflow.apply(day, id: 1, target: Span(h(10, 30), h(11, 30)))
    #expect(r.ok)
    #expect(r.placed[2] == Span(h(9, 30), h(10, 30)))
    #expect(r.placed[3] == Span(h(11, 30), h(12)))
    #expect(r.placed[4] == nil)
}

@Test func aBlockMostlyBelowIsPushedDownInOrder() {
    let r = Reflow.apply(day, id: 1, target: Span(h(9, 45), h(10, 45)))
    #expect(r.placed[2] == Span(h(10, 45), h(11, 45)))
    #expect(r.placed[3] == Span(h(11, 45), h(12, 15)))
}

@Test func pushedBlocksHopOverFixedOnes() {
    let r = Reflow.apply(day + [slot(9, h(11, 30), h(12), movable: false)], id: 2, target: Span(h(10), h(11, 15)))
    #expect(r.ok)
    #expect(r.placed[3] == Span(h(12), h(12, 30)))
    #expect(r.placed[9] == nil)
}

@Test func nothingLandsOnAFixedBlockOrLeavesTheDay() {
    #expect(Reflow.apply(day + [slot(9, h(12), h(13), movable: false)], id: 4, target: Span(h(12, 30), h(13, 30))).blocker == 9)
    let late = [slot(1, h(22), h(23)), slot(2, h(23), h(23, 45))]
    #expect(Reflow.apply(late, id: 1, target: Span(h(22, 45), h(23, 45))).blocker == 2)
}

@Test func flexibleBlocksShrinkBeforeMovingAndKeepTheirWindow() {
    let slots = [slot(1, h(11), h(12)), flexible(2, h(12), h(13), min: 30)]
    #expect(Reflow.apply(slots, id: 1, target: Span(h(11, 30), h(12, 30))).placed[2] == Span(h(12, 30), h(13)))
    #expect(Reflow.apply(slots, id: 1, target: Span(h(11, 45), h(12, 45))).placed[2] == Span(h(12, 45), h(13, 15)))
    let lunch = [slot(1, h(11), h(12)), flexible(2, h(12), h(13), window: Span(h(11, 30), h(14, 30)), min: 30)]
    let r = Reflow.apply(lunch, id: 1, target: Span(h(11, 45), h(14, 15)))
    #expect(r.blocker == 2 && r.refusal == .window)
}

@Test func theHeldBlockStopsAtItsLimits() {
    let lunch = flexible(2, h(12), h(13), window: Span(h(11, 30), h(14, 30)), min: 30)
    let late = Reflow.clamp(lunch, Span(h(19), h(20)), moving: true)
    #expect(late.0 == Span(h(13, 30), h(14, 30)) && late.1 == .windowEnd)
    let short = Reflow.clamp(lunch, Span(h(12), h(12, 15)), moving: false)
    #expect(short.0 == Span(h(12), h(12, 30)) && short.1 == .minLength)
    #expect(Reflow.snap(8) == 15 && Reflow.snap(7) == 0 && Reflow.snap(-8) == -15)
}

private let cal: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "Europe/Paris")!
    return c
}()
private func at(_ hh: Int, _ mm: Int = 0) -> Date { cal.date(from: DateComponents(year: 2026, month: 12, day: 3, hour: hh, minute: mm))! }
private let evening = cal.date(from: DateComponents(year: 2026, month: 12, day: 2, hour: 20))!
private func rule(_ title: String, _ hh: Int, _ minutes: Int, notes: String? = nil, recurring: Bool = false, people: Bool = false, call: Bool = false, now: Date = evening) -> FlexRule {
    FlexRules.classify(title: title, description: notes, start: at(hh), end: at(hh).addingTimeInterval(Double(minutes) * 60), now: now,
                       recurring: recurring, withPeople: people, call: call, readOnly: false, calendar: cal)
}

@Test func defaultsFollowTheSameRulesAsThePhone() {
    let lunch = rule("Déjeuner", 12, 60, recurring: true)
    #expect(lunch.flex == .flexible && lunch.limits.window == Span(h(11, 30), h(14, 30)) && lunch.limits.minLength == 30)
    #expect(rule("Lunch with Sam", 12, 60, notes: "[flex: free]", people: true).locked)
    #expect(rule("Daily standup", 11, 30, recurring: true).why == "it repeats")
    #expect(rule("Daily standup", 11, 30, notes: "[flex: flexible]", recurring: true).limits.maxShift == 60)
    #expect(rule("Focus room", 9, 60, call: true).why == "it's a call")
    #expect(rule("Gym", 8, 60, now: at(10)).why == "it already happened")
    #expect(rule("OOO", 9, 480, notes: "[flex: background]\nBack Monday", people: true).flex == .background)
    #expect(rule("OOO", 9, 480).flex == .free)
    #expect(FlexRules.describe(lunch) == "Flexible between 11:30 and 14:30, at least 30 min (it's a meal)")
}

@Test func flexMarkersSitNextToTheEnergyMarker() {
    let d = FlexMarker.write(EnergyMarker.write("Notes", .high), .flexible)
    #expect(FlexMarker.read(d) == .flexible)
    #expect(EnergyMarker.read(d) == .high)
    #expect(FlexMarker.write(d, nil) == "[energy: high]\nNotes")
}
