import Foundation

public enum MeetLink {
    private static let pattern = try! NSRegularExpression(
        pattern: #"(?:https?://)?meet\.google\.com/(?:lookup/[A-Za-z0-9_-]+|[a-z]{3}-[a-z]{4}-[a-z]{3})(?:\?[^\s<>"')\]]*)?"#,
        options: [.caseInsensitive]
    )

    private static let rule = #"^[ \t]*(?=[-:~]*~)(?=[-:~]*:)[-:~]{20,}[ \t]*$"#
    private static let inviteBlock = try! NSRegularExpression(pattern: rule + ".*?" + rule + #"\n?"#, options: [.dotMatchesLineSeparators, .anchorsMatchLines])
    private static let openBlock = try! NSRegularExpression(pattern: rule + ".*", options: [.dotMatchesLineSeparators, .anchorsMatchLines])

    public static func stripInvite(_ text: String?) -> String? {
        guard let text else { return nil }
        var out = inviteBlock.stringByReplacingMatches(in: text, range: NSRange(text.startIndex..., in: text), withTemplate: "")
        if let m = openBlock.firstMatch(in: out, range: NSRange(out.startIndex..., in: out)), let r = Range(m.range, in: out),
           pattern.firstMatch(in: String(out[r]), range: NSRange(location: 0, length: m.range.length)) != nil {
            out.removeSubrange(r)
        }
        out = out.trimmingCharacters(in: .whitespacesAndNewlines)
        return out.isEmpty ? nil : out
    }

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
