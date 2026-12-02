import AppKit
import RemindrCore
import SwiftUI

@MainActor
enum Shots {
    static func render(store: Store, to dir: URL) {
        _ = NSApplication.shared
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let views: [(String, AnyView, CGSize)] = [
            ("today", AnyView(TodayView()), CGSize(width: 820, height: 900)),
            ("agenda", AnyView(AgendaView()), CGSize(width: 900, height: 800)),
            ("week", AnyView(AgendaView(week: true)), CGSize(width: 940, height: 760)),
            ("week-drag", AnyView(AgendaView(week: true, drag: WeekDrag(id: "s42", edit: .move, minutes: 62, days: 0))), CGSize(width: 940, height: 760)),
            ("week-refused", AnyView(AgendaView(week: true, drag: WeekDrag(id: "s42", edit: .move, minutes: 185, days: 0))), CGSize(width: 940, height: 760)),
            ("week-resize", AnyView(AgendaView(week: true, drag: WeekDrag(id: "s42", edit: .end, minutes: 30, days: 0))), CGSize(width: 940, height: 760)),
            ("week-nextday", AnyView(AgendaView(week: true, drag: WeekDrag(id: "s42", edit: .move, minutes: 420, days: -1))), CGSize(width: 940, height: 760)),
            ("detail", AnyView(store.events.first { $0.id == "s42" }.map { EventDetail(event: $0, dismiss: {}) }), CGSize(width: 340, height: 330)),
            ("tasks", AnyView(TasksView()), CGSize(width: 820, height: 640)),
            ("plan", AnyView(PlanView()), CGSize(width: 820, height: 600)),
            ("timer", AnyView(TimerFace(now: Date(), close: {}).frame(width: 300, height: 132)), CGSize(width: 300, height: 132)),
        ]
        for scheme in [ColorScheme.light, .dark] {
            for (name, view, size) in views {
                let content = view
                    .environment(store)
                    .environment(\.colorScheme, scheme)
                    .frame(width: size.width, height: size.height)
                    .background(Color(nsColor: .windowBackgroundColor))
                let host = NSHostingView(rootView: content)
                host.frame = NSRect(origin: .zero, size: size)
                host.appearance = NSAppearance(named: scheme == .dark ? .darkAqua : .aqua)
                let window = NSWindow(contentRect: host.frame, styleMask: [.borderless], backing: .buffered, defer: false)
                window.contentView = host
                window.appearance = host.appearance
                host.layoutSubtreeIfNeeded()
                RunLoop.main.run(until: Date().addingTimeInterval(0.4))
                guard let rep = host.bitmapImageRepForCachingDisplay(in: host.bounds) else { continue }
                host.cacheDisplay(in: host.bounds, to: rep)
                let file = dir.appendingPathComponent("\(name)-\(scheme == .dark ? "dark" : "light").png")
                try? rep.representation(using: .png, properties: [:])?.write(to: file)
            }
        }
    }
}
