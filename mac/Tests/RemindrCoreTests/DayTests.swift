import Foundation
import Testing
@testable import RemindrCore

private let cal: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "Europe/Paris")!
    return c
}()

private func at(_ h: Int, _ m: Int = 0, day: Int = 1) -> Date {
    cal.date(from: DateComponents(year: 2026, month: 12, day: day, hour: h, minute: m))!
}

private let admin = QuickSlot(name: "Admin block", minutes: 15, flexible: true, maxMinutes: 60, energy: .low)
private let deep = QuickSlot(name: "Deep work", minutes: 90, flexible: true, maxMinutes: 180, energy: .high)
private let walk = QuickSlot(name: "Walk outside", minutes: 20)
private let busy = [
    Block(title: "Deep", start: at(9), end: at(11)), Block(title: "Sync", start: at(11, 15), end: at(12)),
    Block(title: "Lunch", start: at(12, 30), end: at(13, 30)), Block(title: "Late", start: at(15), end: at(21)),
]

@Test func fillsGapsWithSlotsThatFitInLengthAndEnergy() {
    let s = GapSuggestions.forDay(at(0), now: at(9, 2), busy: busy, slots: [deep, admin, walk], calendar: cal)
    #expect(s.map(\.slot.name) == ["Walk outside", "Admin block"])
    #expect(s[0].start == at(12, 5) && s[0].minutes == 20)
    #expect(s[1].start == at(13, 35) && s[1].minutes == 60)
}

@Test func skipsSlotsAlreadyOnTheDayAndPastDays() {
    let s = GapSuggestions.forDay(at(0), now: at(9, 2), busy: busy + [Block(title: "walk outside", start: at(8), end: at(8, 20))], slots: [walk, admin], calendar: cal)
    #expect(s.map(\.slot.name) == ["Admin block"])
    #expect(GapSuggestions.forDay(at(0, day: 1), now: at(9, day: 2), busy: [], slots: [walk], calendar: cal).isEmpty)
}

@Test func dayLoadWeighsHoursByEnergy() {
    func block(_ hours: Double, _ e: Energy? = nil) -> Block { Block(title: "x", start: at(9), end: at(9).addingTimeInterval(hours * 3600), energy: e) }
    #expect(DayLoad.level([]) == .free)
    #expect(DayLoad.level([block(1)]) == .light)
    #expect(DayLoad.level([block(1, .high)]) == .moderate)
    #expect(DayLoad.level([block(4)]) == .heavy)
    #expect(DayLoad.level([block(5, .low)]) == .moderate)
}

@Test func hidesGooglesInviteBlock() {
    let rule = "-::~:~::~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~:~::~:~::-"
    let block = "\(rule)\nJoin with Google Meet: https://meet.google.com/xtb-ifng-pqd\nOr dial: (GB) +44 20 3937 3265 PIN: 447647807#\n\nPlease do not edit this section.\n\(rule)"
    #expect(MeetLink.stripInvite("Agenda: budget review\n\n\(block)") == "Agenda: budget review")
    #expect(MeetLink.stripInvite("Before\n\(block)\nAfter") == "Before\nAfter")
    #expect(MeetLink.stripInvite(block) == nil)
    #expect(MeetLink.stripInvite("\(rule)\nJoin with Google Meet: https://meet.google.com/xtb-ifng-pqd") == nil)
    #expect(MeetLink.stripInvite("Notes\n--------------------------\nmore") == "Notes\n--------------------------\nmore")
    #expect(MeetLink.find(block)?.absoluteString == "https://meet.google.com/xtb-ifng-pqd")
}
