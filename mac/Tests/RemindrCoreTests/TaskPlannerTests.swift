import RemindrCore
import Testing

private func h(_ hour: Int, _ minute: Int = 0) -> Int { hour * 60 + minute }
private let week = TaskPlanner.windows(days: 7, dayStart: h(9), dayEnd: h(20))

@Test func earliestDeadlineGoesFirstIntoTheFirstGapThatFits() {
    let p = TaskPlanner.plan(
        [TaskSpec(id: "later", length: 60, deadline: Reflow.day * 3), TaskSpec(id: "soon", length: 45, deadline: h(18))],
        busy: [Span(h(9), h(10)), Span(h(10, 30), h(12))], from: h(8, 50), windows: week
    )
    #expect(p.placed["soon"] == Span(h(12), h(12, 45)))
    #expect(p.placed["later"] == Span(h(12, 45), h(13, 45)))
    #expect(p.late.isEmpty)
}

@Test func aTaskThatCannotMakeItsDeadlineIsPlacedLaterAndFlagged() {
    let p = TaskPlanner.plan([TaskSpec(id: "report", length: 60, deadline: h(20))], busy: [Span(h(9), h(20))], from: h(9), windows: week)
    #expect(p.placed["report"] == Span(Reflow.day + h(9), Reflow.day + h(10)))
    #expect(p.late == ["report"])
}

@Test func startsAfterNowOnAQuarterHourAndStaysInsideTheDay() {
    let p = TaskPlanner.plan([TaskSpec(id: "a", length: 90)], busy: [], from: h(19, 7), windows: week)
    #expect(p.placed["a"] == Span(Reflow.day + h(9), Reflow.day + h(10, 30)))
}

@Test func taskMarkersRoundTrip() {
    let notes = TaskMarker.write("[flex: free]", TaskTag(uid: "ABC-123@nextcloud", auto: true))
    #expect(TaskMarker.read(notes) == TaskTag(uid: "ABC-123@nextcloud", auto: true))
    #expect(TaskMarker.write(notes, nil) == "[flex: free]")
    #expect(LengthMarker.write("buy milk", 90) == "[length: 1h30]\nbuy milk")
    #expect(LengthMarker.read(LengthMarker.write("buy milk", 90)) == 90)
    #expect(LengthMarker.read("[length: 45m]") == 45)
    #expect(LengthMarker.read("[length: 2h]") == 120)
    #expect(LengthMarker.read("no marker") == nil)
}
