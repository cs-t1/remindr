import AppKit
import RemindrCore
import SwiftUI

@MainActor
enum Shots {
    static func render(store: Store, to dir: URL) {
        _ = NSApplication.shared
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        func shell(_ pane: Pane, _ mode: CalMode = .week, drag: WeekDrag? = nil, search: String = "") -> AnyView {
            let nav = Nav()
            nav.pane = pane
            nav.mode = mode
            nav.search = search
            return AnyView(MainShell(preview: drag).environment(nav))
        }
        let wide = CGSize(width: 1360, height: 860)
        let views: [(String, AnyView, CGSize)] = [
            ("week", shell(.agenda), wide),
            ("day", shell(.agenda, .day), wide),
            ("month", shell(.agenda, .month), wide),
            ("list", shell(.agenda, .list), wide),
            ("search", shell(.agenda, search: "lunch"), wide),
            ("today", shell(.today), wide),
            ("tasks", shell(.tasks), wide),
            ("tasks-narrow", shell(.tasks), CGSize(width: 980, height: 700)),
            ("plan", shell(.plan), wide),
            ("week-drag", shell(.agenda, drag: WeekDrag(id: "s42", edit: .move, minutes: 62, days: 0)), wide),
            ("week-refused", shell(.agenda, drag: WeekDrag(id: "s42", edit: .move, minutes: 185, days: 0)), wide),
            ("week-resize", shell(.agenda, drag: WeekDrag(id: "s42", edit: .end, minutes: 30, days: 0)), wide),
            ("week-nextday", shell(.agenda, drag: WeekDrag(id: "s42", edit: .move, minutes: 420, days: -1)), wide),
            ("week-sleep", shell(.agenda, drag: WeekDrag(id: "s45", edit: .move, minutes: -60, days: 0)), wide),
            ("week-office", shell(.agenda, drag: WeekDrag(id: "s47", edit: .move, minutes: 60, days: 0)), wide),
            ("week-office-resize", shell(.agenda, drag: WeekDrag(id: "s47", edit: .start, minutes: -60, days: 0)), wide),
            ("detail", AnyView(store.events.first { $0.id == "s42" }.map { EventDetail(event: $0, dismiss: {}) }), CGSize(width: 340, height: 330)),
            ("timer", AnyView(TimerFace(now: Date(), close: {}).frame(width: 300, height: 132)), CGSize(width: 300, height: 132)),
        ]
        draw(views, store: store, to: dir)
        let before = UserDefaults.standard.string(forKey: "sidebarList")
        UserDefaults.standard.set("tasks", forKey: "sidebarList")
        store.planTasks()
        draw([("week-planned", shell(.agenda), wide), ("tasks-planned", shell(.tasks), wide)], store: store, to: dir)
        UserDefaults.standard.set(before, forKey: "sidebarList")
    }

    private static func draw(_ views: [(String, AnyView, CGSize)], store: Store, to dir: URL) {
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
