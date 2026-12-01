import Testing
@testable import RemindrCore

@Test func findsMeetLinks() {
    #expect(MeetLink.find(nil, "Join: meet.google.com/abc-defg-hij")?.absoluteString == "https://meet.google.com/abc-defg-hij")
    #expect(MeetLink.find("https://zoom.us/j/1", "meet.google.com/") == nil)
}
