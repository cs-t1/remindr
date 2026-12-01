import Foundation

public enum Energy: Int, CaseIterable, Codable, Sendable {
    case low = 1, medium = 2, high = 3

    public var label: String {
        switch self {
        case .low: "Low"
        case .medium: "Medium"
        case .high: "High"
        }
    }

    public var emoji: String {
        switch self {
        case .low: "🪫"
        case .medium: "🔋"
        case .high: "⚡"
        }
    }

    public static func nearest(_ value: Double) -> Energy {
        allCases.min { abs(Double($0.rawValue) - value) < abs(Double($1.rawValue) - value) }!
    }
}

public struct EnergyCurve: Sendable {
    public let hourly: [Double]

    public init(_ hourly: [Double]) {
        precondition(hourly.count == 24)
        self.hourly = hourly
    }

    public func at(_ hour: Int) -> Double { hourly[((hour % 24) + 24) % 24] }
    public func level(at hour: Int) -> Energy { Energy.nearest(at(hour).rounded()) }

    public static let standard = EnergyCurve([
        1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0,
        1.5, 2.0, 2.6, 3.0, 3.0, 2.4,
        1.8, 1.5, 1.7, 2.2, 2.5, 2.3,
        2.0, 1.7, 1.4, 1.2, 1.0,
    ])
}

public enum EnergyMarker {
    private static let regex = try! NSRegularExpression(pattern: #"^\[energy: (low|medium|high)\]\s*\n?"#, options: [.caseInsensitive, .anchorsMatchLines])

    public static func read(_ description: String?) -> Energy? {
        guard let d = description, let m = regex.firstMatch(in: d, range: NSRange(d.startIndex..., in: d)),
              let r = Range(m.range(at: 1), in: d) else { return nil }
        switch d[r].lowercased() {
        case "low": return .low
        case "medium": return .medium
        default: return .high
        }
    }

    public static func write(_ description: String?, _ energy: Energy?) -> String {
        let d = description ?? ""
        let stripped = regex.stringByReplacingMatches(in: d, range: NSRange(d.startIndex..., in: d), withTemplate: "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard let energy else { return stripped }
        let marker = "[energy: \(energy.label.lowercased())]"
        return stripped.isEmpty ? marker : "\(marker)\n\(stripped)"
    }
}
