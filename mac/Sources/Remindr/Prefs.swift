import Foundation
import RemindrCore
import Security

struct QuickSchedule: Codable, Identifiable, Equatable {
    var id = UUID()
    var name: String
    var minutes: Int
    var flexible = false
    var maxMinutes: Int?
    var energy: Energy?
    var calendar: String?

    var summary: String {
        var parts = [flexible ? "≥ \(minutes) min" : "\(minutes) min"]
        if flexible, let maxMinutes { parts[0] += " (up to \(maxMinutes))" }
        if let energy { parts.append("\(energy.emoji) \(energy.label.lowercased()) energy") }
        if let calendar { parts.append(calendar) }
        return parts.joined(separator: " · ")
    }

    static let defaults = [
        QuickSchedule(name: "Admin block", minutes: 15, flexible: true, maxMinutes: 60, energy: .low),
        QuickSchedule(name: "Sport session", minutes: 60, energy: .high),
        QuickSchedule(name: "Deep work", minutes: 90, flexible: true, maxMinutes: 180, energy: .high),
        QuickSchedule(name: "Walk outside", minutes: 20),
    ]
}

struct Prefs: Equatable {
    var hiddenCalendars: Set<String> = []
    var defaultCalendar: String?
    var defaultList: String?
    var hermesURL = ""
    var hermesConversation = "remindr-planning"
    var leadMinutes = 5
    var dayFirst = true
    var floatingTimer = false
    var quickSchedules = QuickSchedule.defaults
    var planStart = 9 * 60
    var planEnd = 20 * 60
    var autoPlan = true

    private static let d = UserDefaults.standard

    static func load() -> Prefs {
        var p = Prefs()
        p.hiddenCalendars = Set(d.stringArray(forKey: "hiddenCalendars") ?? [])
        p.defaultCalendar = d.string(forKey: "defaultCalendar")
        p.defaultList = d.string(forKey: "defaultList")
        p.hermesURL = d.string(forKey: "hermesURL") ?? ""
        p.hermesConversation = d.string(forKey: "hermesConversation") ?? "remindr-planning"
        p.leadMinutes = d.object(forKey: "leadMinutes") as? Int ?? 5
        p.dayFirst = d.object(forKey: "dayFirst") as? Bool ?? true
        p.floatingTimer = d.bool(forKey: "floatingTimer")
        p.planStart = d.object(forKey: "planStart") as? Int ?? 9 * 60
        p.planEnd = d.object(forKey: "planEnd") as? Int ?? 20 * 60
        p.autoPlan = d.object(forKey: "autoPlan") as? Bool ?? true
        if let data = d.data(forKey: "quickSchedules"), let list = try? JSONDecoder().decode([QuickSchedule].self, from: data) {
            p.quickSchedules = list
        }
        return p
    }

    func save() {
        let d = Self.d
        d.set(Array(hiddenCalendars).sorted(), forKey: "hiddenCalendars")
        d.set(defaultCalendar, forKey: "defaultCalendar")
        d.set(defaultList, forKey: "defaultList")
        d.set(hermesURL, forKey: "hermesURL")
        d.set(hermesConversation, forKey: "hermesConversation")
        d.set(leadMinutes, forKey: "leadMinutes")
        d.set(dayFirst, forKey: "dayFirst")
        d.set(floatingTimer, forKey: "floatingTimer")
        d.set(try? JSONEncoder().encode(quickSchedules), forKey: "quickSchedules")
        d.set(planStart, forKey: "planStart")
        d.set(planEnd, forKey: "planEnd")
        d.set(autoPlan, forKey: "autoPlan")
    }
}

enum Keychain {
    private static let service = "io.github.cst1.remindr.mac"

    static func get(_ account: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne,
        ]
        var out: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func set(_ account: String, _ value: String?) {
        let base: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
        ]
        SecItemDelete(base as CFDictionary)
        guard let value, !value.isEmpty else { return }
        var add = base
        add[kSecValueData as String] = Data(value.utf8)
        SecItemAdd(add as CFDictionary, nil)
    }
}
