import AppKit
import RemindrCore
import SwiftUI

@MainActor
final class FloatingTimerController {
    private var panel: NSPanel?

    var isShown: Bool { panel?.isVisible ?? false }

    func toggle(_ store: Store) {
        if isShown { hide() } else { show(store) }
    }

    func show(_ store: Store) {
        if panel == nil {
            let p = NSPanel(contentRect: NSRect(x: 0, y: 0, width: 300, height: 132), styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
            p.isFloatingPanel = true
            p.level = .floating
            p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
            p.isMovableByWindowBackground = true
            p.backgroundColor = .clear
            p.isOpaque = false
            p.hasShadow = true
            p.hidesOnDeactivate = false
            p.contentView = NSHostingView(rootView: TimerView(close: { [weak self] in
                self?.hide()
                store.prefs.floatingTimer = false
            }).environment(store))
            if !p.setFrameUsingName("remindr.timer"), let screen = NSScreen.main?.visibleFrame {
                p.setFrameOrigin(NSPoint(x: screen.maxX - 320, y: screen.maxY - 152))
            }
            p.setFrameAutosaveName("remindr.timer")
            panel = p
        }
        panel?.orderFrontRegardless()
    }

    func hide() {
        panel?.orderOut(nil)
    }
}

struct TimerView: View {
    @Environment(Store.self) private var store
    let close: () -> Void

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            TimerFace(now: context.date, close: close)
        }
        .frame(width: 300, height: 132)
    }
}

struct TimerFace: View {
    @Environment(Store.self) private var store
    let now: Date
    let close: () -> Void
    @State private var hovering = false

    private struct Face {
        let label: String
        let title: String
        let color: Color
        let start: Date?
        let end: Date?
        let meet: URL?
    }

    var body: some View {
        let events = store.visible
        let current = Blocks.current(events, at: now)
        let next = Blocks.next(events, after: now)
        let face: Face = {
            if let f = store.focus, f.end > now { return Face(label: "Focus", title: f.title, color: .accentColor, start: f.start, end: f.end, meet: nil) }
            if let c = current { return Face(label: "until \(Fmt.time.string(from: c.end))", title: c.title, color: c.color, start: c.start, end: c.end, meet: c.meet) }
            if let n = next { return Face(label: "free until \(Fmt.time.string(from: n.start))", title: "Next: \(n.title)", color: .secondary, start: nil, end: n.start, meet: n.meet) }
            return Face(label: "free", title: "Nothing else today", color: .secondary, start: nil, end: nil, meet: nil)
        }()
        let overrun = store.focus.map { $0.end <= now } ?? false

        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Circle().fill(face.color).frame(width: 8, height: 8)
                Text(overrun ? "Time's up: \(store.focus!.title)" : face.title).font(.headline).lineLimit(1)
                Spacer()
                if hovering {
                    Button(action: close) { Image(systemName: "xmark.circle.fill").foregroundStyle(.secondary) }.buttonStyle(.plain).help("Hide")
                }
            }
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(face.end.map { Fmt.countdown($0.timeIntervalSince(now)) } ?? Fmt.time.string(from: now))
                    .font(.system(size: 30, weight: .semibold, design: .rounded))
                    .monospacedDigit()
                Text(face.label).font(.callout).foregroundStyle(.secondary).lineLimit(1)
            }
            if let s = face.start, let e = face.end {
                ProgressView(value: min(1, max(0, now.timeIntervalSince(s) / max(1, e.timeIntervalSince(s))))).tint(face.color)
            }
            HStack {
                if store.focus != nil || current != nil, let n = next {
                    Text("Next · \(n.title) \(Fmt.time.string(from: n.start))").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer()
                if let meet = face.meet, face.start != nil || (face.end?.timeIntervalSince(now) ?? .infinity) < 600 {
                    Button("Join Meet") { NSWorkspace.shared.open(meet) }.controlSize(.small)
                } else if store.focus != nil {
                    if overrun { Button("+10 min") { extend(10) }.controlSize(.small) }
                    Button("Stop") { store.focus = nil }.controlSize(.small)
                } else {
                    Menu("Focus") {
                        ForEach([15, 25, 50], id: \.self) { m in Button("\(m) minutes") { store.startFocus(minutes: m) } }
                    }
                    .menuStyle(.borderlessButton)
                    .fixedSize()
                    .controlSize(.small)
                }
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(.regularMaterial, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: 20, style: .continuous).strokeBorder(.white.opacity(0.08)))
        .onHover { hovering = $0 }
    }

    private func extend(_ minutes: Int) {
        guard let f = store.focus else { return }
        store.focus = FocusTimer(title: f.title, start: f.start, end: max(f.end, now).addingTimeInterval(TimeInterval(minutes * 60)))
    }
}
