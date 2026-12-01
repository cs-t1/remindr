import Foundation
import Testing
@testable import RemindrCore

private let cal: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "Europe/Paris")!
    return c
}()
private let parser = QuickParser(dayFirst: true, calendar: cal)
private let now = d(2026, 11, 30, 10, 0)

private func d(_ y: Int, _ mo: Int, _ day: Int, _ h: Int = 0, _ mi: Int = 0) -> Date {
    cal.date(from: DateComponents(year: y, month: mo, day: day, hour: h, minute: mi))!
}

private func p(_ s: String) -> ParsedEntry { parser.parse(s, now: now) }

@Test func eventWithWeekdayTimeAndLocation() {
    let r = p("Lunch with Sam friday 1pm at Café Flore")
    #expect(r.kind == .event)
    #expect(r.title == "Lunch with Sam")
    #expect(r.start == d(2026, 12, 4, 13, 0))
    #expect(r.end == d(2026, 12, 4, 14, 0))
    #expect(r.location == "Café Flore")
}

@Test func timeRangeAndEnergy() {
    let r = p("Deep work tomorrow 9-11:30am !high")
    #expect(r.title == "Deep work")
    #expect(r.start == d(2026, 12, 1, 9, 0))
    #expect(r.end == d(2026, 12, 1, 11, 30))
    #expect(r.energy == .high)
}

@Test func reminderWithoutDate() {
    let r = p("remind me to call mom !low")
    #expect(r.kind == .reminder)
    #expect(r.title == "Call mom")
    #expect(r.start == nil)
    #expect(r.energy == .low)
}

@Test func relativeReminder() {
    let r = p("remind me to take pills in 2 hours")
    #expect(r.kind == .reminder)
    #expect(r.start == d(2026, 11, 30, 12, 0))
}

@Test func allDayDate() {
    let r = p("Mom's birthday dec 5 every year")
    #expect(r.kind == .event)
    #expect(r.allDay)
    #expect(r.start == d(2026, 12, 5))
    #expect(r.repeatRule == .yearly)
    #expect(r.title == "Mom's birthday")
}

@Test func europeanNumericDateAnd24hTime() {
    let r = p("Dentist 3/12 14h30 for 45m")
    #expect(r.start == d(2026, 12, 3, 14, 30))
    #expect(r.end == d(2026, 12, 3, 15, 15))
    #expect(r.title == "Dentist")
}

@Test func pastTimeTodayRollsToTomorrow() {
    #expect(p("Standup 9:15").start == d(2026, 12, 1, 9, 15))
}

@Test func everyWeekdayAnchorsDate() {
    let r = p("Gym every tuesday 7pm #health")
    #expect(r.repeatRule == .weekly)
    #expect(r.start == d(2026, 12, 1, 19, 0))
    #expect(r.tags == ["health"])
    #expect(r.title == "Gym")
}

@Test func dayPartAndBareAt() {
    #expect(p("Dinner this evening").start == d(2026, 11, 30, 19, 0))
    #expect(p("Call at 3").start == d(2026, 11, 30, 15, 0))
}

@Test func note() {
    let r = p("note: ideas for the trip")
    #expect(r.kind == .note)
    #expect(r.title == "Ideas for the trip")
}
