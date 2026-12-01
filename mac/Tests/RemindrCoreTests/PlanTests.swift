import Foundation
import Testing
@testable import RemindrCore

private let cal: Calendar = {
    var c = Calendar(identifier: .gregorian)
    c.timeZone = TimeZone(identifier: "Europe/Paris")!
    return c
}()

private func d(_ day: Int, _ h: Int, _ m: Int = 0) -> Date {
    cal.date(from: DateComponents(year: 2026, month: 12, day: day, hour: h, minute: m))!
}

@Test func extractsAndValidatesProposals() {
    let text = """
    Let's move standup.
    ```remindr-plan
    {"summary": "s", "items": [
      {"kind": "move_event", "refId": "1", "title": "Standup", "start": "2026-12-01T11:00", "end": "", "reason": "energy"},
      {"kind": "move_event", "refId": "2", "title": "Locked", "start": "2026-12-01T12:00", "reason": ""},
      {"kind": "add_block", "refId": "", "title": "Walk", "start": "2026-12-01T15:00", "end": "2026-12-01T15:30", "blockType": "break", "reason": ""},
      {"kind": "dance", "title": "nope"}
    ]}
    ```
    """
    let (prose, proposals) = PlanRules.extract(text, calendar: cal)
    #expect(prose == "Let's move standup.")
    #expect(proposals.count == 3)
    #expect(proposals[0].start == d(1, 11))
    let ctx = PlanContext(now: d(1, 9), events: [
        PlanEvent(id: 1, title: "Standup", start: d(1, 9, 30), end: d(1, 9, 45), location: nil, energy: nil, movable: true),
        PlanEvent(id: 2, title: "Locked", start: d(1, 10), end: d(1, 11), location: nil, energy: nil, movable: false),
    ], todos: [], calendars: ["Work"], warnings: [])
    #expect(PlanRules.validate(proposals, ctx).map(\.title) == ["Standup", "Walk"])
    #expect(ctx.render(calendar: cal).contains("- 1 | Tue 2026-12-01 09:30 | Tue 2026-12-01 09:45 | Standup | - | - | yes"))
}

@Test func flagsLongBackToBackRuns() {
    let blocks = [Block(title: "A", start: d(1, 9), end: d(1, 10, 30)), Block(title: "B", start: d(1, 10, 35), end: d(1, 12, 10))]
    let warnings = DayChecks.overload(day: d(1, 0), blocks: blocks, calendar: cal)
    #expect(warnings.contains("3 h or more back-to-back from 09:00 with no 10-minute break"))
}

@Test func quickSchedulePromptsSayHowLong() {
    let flexible = PlanRequest.quickSchedule(name: "Admin block", minutes: 15, flexible: true, maxMinutes: 60, energy: .low, calendar: nil, horizon: .today)
    #expect(flexible.prompt.contains("at least 15 minutes long, and longer if there's room (up to 60 minutes)"))
    #expect(flexible.prompt.contains("sometime later today"))
    #expect(flexible.title == "Admin block · today")
    let fixed = PlanRequest.quickSchedule(name: "Sport", minutes: 60, flexible: false, maxMinutes: nil, energy: nil, calendar: "Health", horizon: .week)
    #expect(fixed.prompt.contains("exactly 60 minutes long") && fixed.prompt.contains("my Health calendar") && fixed.contextDays == 7)
}

@Test func hermesAddressesDefaultToPlainHttpAndV1() {
    #expect(HermesClient.normalize("eros.mesh:8642")?.absoluteString == "http://eros.mesh:8642/v1")
    #expect(HermesClient.normalize("https://h.example/v1/")?.absoluteString == "https://h.example/v1")
    #expect(HermesClient.normalize("  ") == nil)
}
