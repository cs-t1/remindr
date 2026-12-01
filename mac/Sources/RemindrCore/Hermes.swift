import Foundation

public struct RunControl: Sendable, Equatable {
    public let runId: String
    public let kind: String
    public let requestId: String
    public let generation: Int?
    public let text: String

    public var isClarify: Bool { kind == "clarify" }
}

public struct HermesReply: Sendable {
    public let text: String
    public let proposals: [Proposal]
}

public enum HermesError: LocalizedError {
    case http(Int, String?)
    case runsUnsupported
    case noRunId
    case failed(String)
    case timedOut

    public var errorDescription: String? {
        switch self {
        case .http(let code, let message): message ?? "Hermes answered HTTP \(code)"
        case .runsUnsupported: "This Hermes has no runs API"
        case .noRunId: "Hermes didn't return a run id"
        case .failed(let message): message
        case .timedOut: "Hermes is still working after 15 minutes"
        }
    }
}

public final class HermesClient: @unchecked Sendable {
    private let base: URL
    private let key: String
    private let conversation: String
    private let session: URLSession

    public init(baseURL: URL, key: String, conversation: String) {
        self.base = baseURL
        self.key = key
        self.conversation = conversation
        let config = URLSessionConfiguration.ephemeral
        config.timeoutIntervalForRequest = 60
        config.timeoutIntervalForResource = 300
        self.session = URLSession(configuration: config)
    }

    public static func normalize(_ raw: String) -> URL? {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !s.isEmpty else { return nil }
        if !s.contains("://") { s = "https://" + s }
        while s.hasSuffix("/") { s.removeLast() }
        if !s.hasSuffix("/v1") { s += "/v1" }
        return URL(string: s)
    }

    private func call(_ method: String, _ path: String, _ body: [String: Any]? = nil) async throws -> [String: Any] {
        var req = URLRequest(url: base.appendingPathComponent(path))
        req.httpMethod = method
        req.setValue("Bearer \(key)", forHTTPHeaderField: "Authorization")
        if let body {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await session.data(for: req)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        let json = (try? JSONSerialization.jsonObject(with: data.isEmpty ? Data("{}".utf8) : data)) as? [String: Any] ?? [:]
        if code == 404 && path == "runs" { throw HermesError.runsUnsupported }
        guard (200..<300).contains(code) else {
            let message = (json["error"] as? [String: Any])?["message"] as? String
            throw HermesError.http(code, (message?.isEmpty ?? true) ? nil : message)
        }
        return json
    }

    public func models() async throws -> Int {
        let json = try await call("GET", "models")
        return (json["data"] as? [Any])?.count ?? 0
    }

    public func send(_ userText: String, context: PlanContext, onControl: @escaping @Sendable (RunControl?) -> Void, onStatus: @escaping @Sendable (String) -> Void) async throws -> HermesReply {
        let input = "[remindr context — my calendar app, refreshed with this message]\n" + context.render() + "\n[me]\n" + userText
        let text: String
        do {
            text = try await run(input, onControl: onControl, onStatus: onStatus)
        } catch HermesError.runsUnsupported {
            text = try await respond(input)
        }
        let (prose, proposals) = PlanRules.extract(text)
        return HermesReply(text: prose, proposals: PlanRules.validate(proposals, context))
    }

    private func respond(_ input: String) async throws -> String {
        let json = try await call("POST", "responses", ["model": "hermes", "instructions": Self.instructions, "conversation": conversation, "input": input])
        let output = json["output"] as? [[String: Any]] ?? []
        return output.flatMap { ($0["content"] as? [[String: Any]]) ?? [] }
            .compactMap { $0["text"] as? String }
            .joined(separator: "\n")
    }

    private func run(_ input: String, onControl: @Sendable (RunControl?) -> Void, onStatus: @Sendable (String) -> Void) async throws -> String {
        let started = try await call("POST", "runs", ["input": input, "instructions": Self.instructions, "session_id": conversation, "model": "hermes"])
        let runId = (started["run_id"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? (started["id"] as? String) ?? ""
        guard !runId.isEmpty else { throw HermesError.noRunId }
        var shown: String?
        let deadline = Date().addingTimeInterval(15 * 60)
        while Date() < deadline {
            let st = try await call("GET", "runs/\(runId)")
            let status = st["status"] as? String ?? ""
            switch status {
            case "completed":
                onControl(nil)
                if let s = st["output"] as? String { return s }
                if let o = st["output"], let data = try? JSONSerialization.data(withJSONObject: o) { return String(decoding: data, as: UTF8.self) }
                return ""
            case "failed", "cancelled", "interrupted":
                onControl(nil)
                let err = st["error"]
                let message = (err as? [String: Any])?["message"] as? String ?? (err as? String) ?? "Run \(status)"
                throw HermesError.failed(message)
            default:
                break
            }
            let control = (st["pending_controls"] as? [[String: Any]])?.first.map { parseControl(runId, $0) }
            if control?.requestId != shown {
                shown = control?.requestId
                onControl(control)
            }
            onStatus(control != nil ? "Waiting for you" : (status.isEmpty ? "working" : status.replacingOccurrences(of: "_", with: " ")))
            try await Task.sleep(nanoseconds: 1_500_000_000)
        }
        throw HermesError.timedOut
    }

    private func parseControl(_ runId: String, _ n: [String: Any]) -> RunControl {
        func str(_ k: String) -> String? { (n[k] as? String).flatMap { $0.isEmpty ? nil : $0 } }
        let kind = ["kind", "type", "control"].compactMap(str).first ?? "approval"
        let text = ["description", "question", "prompt", "command", "title", "summary", "message"].compactMap(str).first
            ?? [str("tool"), str("preview")].compactMap { $0 }.joined(separator: ": ")
        return RunControl(
            runId: runId,
            kind: kind.localizedCaseInsensitiveContains("clarif") ? "clarify" : "approval",
            requestId: str("prompt_id") ?? str("request_id") ?? "",
            generation: n["execution_generation"] as? Int,
            text: text.isEmpty ? "Hermes needs your answer" : text
        )
    }

    public func approve(_ c: RunControl, choice: String) async throws {
        _ = try await call("POST", "runs/\(c.runId)/approval", ["request_id": c.requestId, "execution_generation": c.generation as Any, "choice": choice])
    }

    public func clarify(_ c: RunControl, answer: String) async throws {
        _ = try await call("POST", "runs/\(c.runId)/clarify", ["request_id": c.requestId, "execution_generation": c.generation as Any, "answer": answer])
    }

    public static let instructions = """
    This conversation comes from remindr, my calendar, notes and reminders app. Each message starts with a fresh [remindr context] block: my events, open to-dos, energy curve and current energy, sleep, and commute. Treat it as the current truth about my schedule.
    Help me plan and reshuffle my day like a calm planning partner who knows I have ADHD: short replies, concrete times, kind tone.
    When you want to change my schedule, don't edit calendars yourself. End your reply with exactly one fenced block tagged remindr-plan holding JSON, and the app will show each item as a card I can apply:
    ```remindr-plan
    {"summary": "one line", "items": [
      {"kind": "schedule_todo|move_event|add_block|bedtime|wake", "refId": "id from the context or empty", "title": "label", "start": "yyyy-MM-ddTHH:mm", "end": "yyyy-MM-ddTHH:mm or empty", "blockType": "commute|break|focus|meal|wind_down or empty", "calendar": "one of my calendars for new blocks, or empty", "reason": "short why"}
    ]}
    ```
    A wake item sets a wake-up alarm on my phone for that time.
    Only move events marked movable=yes. Match to-dos to my energy curve, account for travel time between places, and lighten the day after a short night. Omit the block when nothing should change.
    """
}
