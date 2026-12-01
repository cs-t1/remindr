import Foundation

public enum MeetLink {
    private static let pattern = try! NSRegularExpression(
        pattern: #"(?:https?://)?meet\.google\.com/(?:lookup/[A-Za-z0-9_-]+|[a-z]{3}-[a-z]{4}-[a-z]{3})(?:\?[^\s<>"')\]]*)?"#,
        options: [.caseInsensitive]
    )

    public static func find(_ texts: String?...) -> URL? {
        for text in texts.compactMap({ $0 }) {
            let range = NSRange(text.startIndex..., in: text)
            guard let m = pattern.firstMatch(in: text, range: range), let r = Range(m.range, in: text) else { continue }
            let raw = String(text[r])
            return URL(string: raw.lowercased().hasPrefix("http") ? raw : "https://" + raw)
        }
        return nil
    }
}
