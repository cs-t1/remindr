import AppKit
import RemindrCore
import SwiftUI
import UserNotifications

enum Pane: String, CaseIterable, Identifiable {
    case today, agenda, tasks, plan

    var id: String { rawValue }
    var title: String { rawValue.capitalized }
    var symbol: String {
        switch self {
        case .today: "sun.max"
        case .agenda: "calendar"
        case .tasks: "checklist"
        case .plan: "sparkles"
        }
    }
}

@MainActor
final class AppDelegate: NSObject, NSApplicationDelegate, UNUserNotificationCenterDelegate {
    static var store: Store!
    let timer = FloatingTimerController()

    func applicationDidFinishLaunching(_ notification: Notification) {
        if Bundle.main.bundleIdentifier != nil {
            let center = UNUserNotificationCenter.current()
            center.delegate = self
            let join = UNNotificationAction(identifier: "join", title: "Join Meet", options: [.foreground])
            center.setNotificationCategories([UNNotificationCategory(identifier: "meet", actions: [join], intentIdentifiers: [])])
        }
        if Self.store.prefs.floatingTimer { timer.show(Self.store) }
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions {
        [.banner, .sound]
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        if response.actionIdentifier == "join", let s = response.notification.request.content.userInfo["meet"] as? String, let url = URL(string: s) {
            await MainActor.run { _ = NSWorkspace.shared.open(url) }
        }
    }

    func toggleTimer() {
        timer.toggle(Self.store)
        Self.store.prefs.floatingTimer = timer.isShown
    }
}

@main
struct RemindrApp: App {
    @NSApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @State private var store: Store
    @State private var pane: Pane = .today
    @State private var quickAdd = false

    init() {
        let args = CommandLine.arguments
        let store = Store(sample: args.contains("--sample"))
        AppDelegate.store = store
        _store = State(initialValue: store)
        if let i = args.firstIndex(of: "--check-hermes"), i + 1 < args.count {
            Self.checkHermes(args[i + 1])
        }
        if let i = args.firstIndex(of: "--render-shots"), i + 1 < args.count {
            Shots.render(store: store, to: URL(fileURLWithPath: args[i + 1]))
            exit(0)
        }
    }

    private static func checkHermes(_ raw: String) -> Never {
        guard let url = HermesClient.normalize(raw) else {
            print("bad url")
            exit(2)
        }
        let client = HermesClient(baseURL: url, key: ProcessInfo.processInfo.environment["REMINDR_HERMES_KEY"] ?? "", conversation: "remindr-planning")
        let done = DispatchSemaphore(value: 0)
        nonisolated(unsafe) var code: Int32 = 1
        Task.detached {
            do {
                print("models: \(try await client.models())")
                let ctx = PlanContext(now: Date(), events: [], todos: [], calendars: [], warnings: [])
                let reply = try await client.send(PlanRequest.organize(.today).prompt, context: ctx, onControl: { ctl in
                    if let ctl {
                        print("asked: \(ctl.text)")
                        Task.detached { try? await client.approve(ctl, choice: "once") }
                    }
                }, onStatus: { _ in })
                print("reply: \(reply.text)")
                print("proposals: \(reply.proposals.map(\.title))")
                code = 0
            } catch {
                print("failed: \(error.localizedDescription)")
            }
            done.signal()
        }
        done.wait()
        exit(code)
    }

    var body: some Scene {
        Window("remindr", id: "main") {
            RootView(pane: $pane, quickAdd: $quickAdd)
                .environment(store)
                .task { await store.start() }
                .frame(minWidth: 820, minHeight: 560)
        }
        .defaultSize(width: 1120, height: 760)
        .commands {
            CommandGroup(replacing: .newItem) {
                Button("Quick Add") { pane = pane == .plan ? .today : pane; quickAdd = true }.keyboardShortcut("n")
            }
            CommandMenu("Go") {
                ForEach(Array(Pane.allCases.enumerated()), id: \.element) { i, p in
                    Button(p.title) { pane = p }.keyboardShortcut(KeyEquivalent(Character("\(i + 1)")))
                }
                Divider()
                Button("Refresh") { store.reload() }.keyboardShortcut("r")
                Button("Floating Timer") { delegate.toggleTimer() }.keyboardShortcut("t")
            }
        }

        MenuBarExtra {
            MenuBarContent(openMain: { pane = .today }, toggleTimer: delegate.toggleTimer)
                .environment(store)
        } label: {
            MenuBarLabel().environment(store)
        }

        Settings {
            SettingsView().environment(store)
        }
    }
}

struct RootView: View {
    @Environment(Store.self) private var store
    @Binding var pane: Pane
    @Binding var quickAdd: Bool

    var body: some View {
        NavigationSplitView {
            List(Pane.allCases, selection: Binding(get: { pane }, set: { if let p = $0 { pane = p } })) { p in
                Label(p.title, systemImage: p.symbol).tag(p)
            }
            .navigationSplitViewColumnWidth(min: 160, ideal: 180)
        } detail: {
            Group {
                switch pane {
                case .today: TodayView()
                case .agenda: AgendaView()
                case .tasks: TasksView()
                case .plan: PlanView()
                }
            }
            .toolbar {
                if pane != .plan {
                    ToolbarItem {
                        Button { quickAdd.toggle() } label: { Label("Quick Add", systemImage: "plus") }
                            .popover(isPresented: $quickAdd, arrowEdge: .bottom) { QuickAddPopover(done: { quickAdd = false }) }
                    }
                }
                ToolbarItem {
                    Button { store.reload() } label: { Label("Refresh", systemImage: "arrow.clockwise") }
                }
            }
        }
        .overlay(alignment: .bottom) { Toast() }
    }
}

struct Toast: View {
    @Environment(Store.self) private var store

    var body: some View {
        if let text = store.toast {
            HStack(spacing: 12) {
                Text(text)
                if let undo = store.toastUndo {
                    Button("Undo") {
                        undo()
                        store.toastUndo = nil
                        store.toast = nil
                    }
                    .buttonStyle(.link)
                }
            }
            .font(.callout)
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(.regularMaterial, in: Capsule())
            .padding(.bottom, 20)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .task(id: text) {
                try? await Task.sleep(nanoseconds: store.toastUndo == nil ? 3_000_000_000 : 6_000_000_000)
                withAnimation {
                    store.toast = nil
                    store.toastUndo = nil
                }
            }
        }
    }
}

struct MenuBarLabel: View {
    @Environment(Store.self) private var store

    var body: some View {
        let now = store.now
        if let f = store.focus, f.end > now {
            Label("\(Fmt.duration(f.end.timeIntervalSince(now)))", systemImage: "timer")
        } else if let c = Blocks.current(store.visible, at: now) {
            Label("\(c.title.prefix(18)) · \(Fmt.duration(c.end.timeIntervalSince(now)))", systemImage: "calendar")
        } else if let n = Blocks.next(store.visible, after: now) {
            Label("\(n.title.prefix(18)) \(Fmt.time.string(from: n.start))", systemImage: "calendar")
        } else {
            Image(systemName: "calendar")
        }
    }
}

struct MenuBarContent: View {
    @Environment(Store.self) private var store
    @Environment(\.openWindow) private var openWindow
    let openMain: () -> Void
    let toggleTimer: () -> Void

    var body: some View {
        let now = store.now
        let today = store.visible.filter { !$0.allDay && !$0.declined && $0.end > now && Calendar.current.isDate($0.start, inSameDayAs: now) }.prefix(6)
        if today.isEmpty {
            Text("Nothing else today")
        }
        ForEach(today) { e in
            if let meet = e.meet, e.start.timeIntervalSince(now) < 15 * 60 {
                Button("\(Fmt.time.string(from: e.start))  \(e.title) — Join Meet") { NSWorkspace.shared.open(meet) }
            } else {
                Text("\(Fmt.time.string(from: e.start))  \(e.title)")
            }
        }
        Divider()
        Button("Floating Timer") { toggleTimer() }.keyboardShortcut("t")
        Button("Open remindr") {
            openMain()
            openWindow(id: "main")
            NSApp.activate(ignoringOtherApps: true)
        }
        Button("Refresh") { store.reload() }
        Divider()
        Button("Quit remindr") { NSApp.terminate(nil) }.keyboardShortcut("q")
    }
}
