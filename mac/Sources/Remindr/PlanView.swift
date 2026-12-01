import RemindrCore
import SwiftUI

struct PlanView: View {
    @Environment(Store.self) private var store
    @Environment(\.openSettings) private var openSettings
    @AppStorage("planHorizon") private var horizon = PlanHorizon.today.rawValue
    @State private var custom = ""
    @State private var asking = false

    var body: some View {
        let h = PlanHorizon(rawValue: horizon) ?? .today
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                if !store.hermesReady {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Connect Hermes to plan").font(.title3.weight(.semibold))
                        Text("Add your Hermes URL and key in Settings. Each button below sends Hermes your calendar and to-dos and comes back with changes you can apply.").font(.callout)
                        Button("Open Settings") { openSettings() }.buttonStyle(.borderedProminent)
                    }
                    .foregroundStyle(PillTint.lavender.content)
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(PillTint.lavender.container, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                }

                VStack(alignment: .leading, spacing: 10) {
                    HStack {
                        Text("Quick schedules").font(.headline)
                        Spacer()
                        Picker("", selection: $horizon) {
                            ForEach([PlanHorizon.today, .tomorrow, .week, .month], id: \.self) { Text($0.label).tag($0.rawValue) }
                        }
                        .pickerStyle(.segmented)
                        .frame(width: 330)
                    }
                    FlowPills {
                        ForEach(Array(store.prefs.quickSchedules.enumerated()), id: \.element.id) { i, q in
                            Pill(title: q.name, detail: q.summary, emoji: emojiFor(q.name), tint: PillTint.allCases[i % PillTint.allCases.count]) {
                                store.run(.quickSchedule(name: q.name, minutes: q.minutes, flexible: q.flexible, maxMinutes: q.maxMinutes, energy: q.energy, calendar: q.calendar, horizon: h))
                            }
                        }
                        Pill(title: "Edit", detail: nil, emoji: "✏️", tint: nil) { openSettings() }
                    }
                }

                VStack(alignment: .leading, spacing: 10) {
                    Text("Shape the day").font(.headline)
                    FlowPills {
                        Pill(title: "Organize today", detail: nil, emoji: "☀️", tint: .butter) { store.run(.organize(.today)) }
                        Pill(title: "Organize tomorrow", detail: nil, emoji: "🌅", tint: .peach) { store.run(.organize(.tomorrow)) }
                        Pill(title: "Organize the week", detail: nil, emoji: "🗓️", tint: .sky) { store.run(.organize(.week)) }
                        Pill(title: "Offload today", detail: nil, emoji: "🪶", tint: .mint) { store.run(.offload) }
                        Pill(title: "Load today more", detail: nil, emoji: "⚡", tint: .rose) { store.run(.loadMore) }
                        Pill(title: "Something else…", detail: nil, emoji: "💬", tint: nil) { asking.toggle() }
                    }
                    if asking {
                        HStack {
                            TextField("Slept badly, push the hard stuff to the afternoon…", text: $custom)
                                .textFieldStyle(.roundedBorder)
                                .onSubmit(sendCustom)
                            Button("Ask Hermes", action: sendCustom).disabled(custom.trimmingCharacters(in: .whitespaces).isEmpty)
                        }
                    }
                }

                if store.thinking {
                    HStack(spacing: 10) {
                        ProgressView().controlSize(.small)
                        Text(store.runStatus.map { "Hermes · \($0)" } ?? "Hermes is thinking…").foregroundStyle(.secondary)
                    }
                }
                if let c = store.control { ControlCard(control: c) }
                ForEach(store.results) { ResultCard(result: $0) }
            }
            .disabled(!store.hermesReady && !store.sample)
            .padding(24)
            .frame(maxWidth: 820, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .navigationTitle("Plan")
        .navigationSubtitle(store.hermesReady ? "Hermes · \(store.prefs.hermesConversation)" : "")
    }

    private func sendCustom() {
        let t = custom.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.isEmpty else { return }
        store.run(.custom(t))
        custom = ""
        asking = false
    }
}

private struct FlowPills<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        PillLayout(spacing: 8) { content }
    }
}

private struct PillLayout: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 600
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width {
                x = 0
                y += row + spacing
                row = 0
            }
            x += size.width + spacing
            row = max(row, size.height)
        }
        return CGSize(width: width, height: y + row)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, row: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX {
                x = bounds.minX
                y += row + spacing
                row = 0
            }
            s.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            row = max(row, size.height)
        }
    }
}

private struct Pill: View {
    @Environment(Store.self) private var store
    let title: String
    let detail: String?
    let emoji: String
    let tint: PillTint?
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                Text(emoji).font(.title3)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.body.weight(.semibold))
                    if let detail { Text(detail).font(.caption).opacity(0.75) }
                }
            }
            .foregroundStyle(tint?.content ?? .primary)
            .padding(.leading, 12)
            .padding(.trailing, 16)
            .padding(.vertical, detail == nil ? 9 : 7)
            .background(tint?.container ?? .clear, in: Capsule())
            .overlay(Capsule().strokeBorder(tint == nil ? AnyShapeStyle(.quaternary) : AnyShapeStyle(.clear)))
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .disabled(store.thinking)
        .opacity(store.thinking ? 0.5 : 1)
    }
}

private struct ResultCard: View {
    @Environment(Store.self) private var store
    let result: PlanResult

    var body: some View {
        Card {
            HStack {
                Text(result.title).font(.headline)
                Spacer()
                let open = result.proposals.filter { !result.applied.contains($0.id) }
                if open.count > 1 {
                    Button("Apply all") { store.applyAll(result) }.buttonStyle(.borderedProminent)
                }
                Button { store.results.removeAll { $0.id == result.id } } label: { Image(systemName: "xmark") }
                    .buttonStyle(.borderless)
                    .help("Dismiss")
            }
            if !result.text.isEmpty {
                Text(result.text).textSelection(.enabled).foregroundStyle(result.failed ? .red : .primary)
            }
            if result.proposals.isEmpty && !result.failed {
                Text("No changes suggested.").font(.callout).foregroundStyle(.secondary)
            }
            ForEach(result.proposals) { p in ProposalRow(proposal: p, applied: result.applied.contains(p.id)) { store.apply(p, in: result) } }
        }
    }
}

private struct ProposalRow: View {
    let proposal: Proposal
    let applied: Bool
    let apply: () -> Void

    var body: some View {
        let kind: String = {
            switch proposal.kind {
            case .moveEvent: "Move"
            case .wake: "Wake-up"
            case .bedtime: "Bedtime"
            case .scheduleTodo: "To-do"
            case .addBlock: proposal.blockType?.replacingOccurrences(of: "_", with: " ").capitalized ?? "Add"
            }
        }()
        HStack(alignment: .top, spacing: 10) {
            Tag(text: kind)
            VStack(alignment: .leading, spacing: 2) {
                Text(proposal.title).font(.body.weight(.medium))
                if let s = proposal.start {
                    Text("\(Fmt.dayTitle(s)) \(Fmt.time.string(from: s))" + (proposal.end.map { " – \(Fmt.time.string(from: $0))" } ?? "") + (proposal.calendar.map { " · \($0)" } ?? ""))
                        .font(.callout)
                        .foregroundStyle(.secondary)
                }
                if !proposal.reason.isEmpty { Text(proposal.reason).font(.caption).foregroundStyle(.secondary) }
            }
            Spacer()
            if applied {
                Label("Done", systemImage: "checkmark").foregroundStyle(Color.accentColor)
            } else {
                Button("Apply", action: apply)
            }
        }
        .padding(.vertical, 4)
    }
}

private struct ControlCard: View {
    @Environment(Store.self) private var store
    let control: RunControl
    @State private var answer = ""

    var body: some View {
        Card {
            Text(control.isClarify ? "Hermes has a question" : "Hermes wants to run something").font(.headline)
            Text(control.text).textSelection(.enabled)
            if control.isClarify {
                HStack {
                    TextField("Your answer", text: $answer).textFieldStyle(.roundedBorder).onSubmit { store.answer(answer) }
                    Button("Answer") { store.answer(answer) }.disabled(answer.isEmpty)
                }
            } else {
                HStack {
                    Button("Allow once") { store.answer("once") }.buttonStyle(.borderedProminent)
                    Button("This session") { store.answer("session") }
                    Button("Always") { store.answer("always") }
                    Button("Deny") { store.answer("deny") }
                }
            }
        }
    }
}
