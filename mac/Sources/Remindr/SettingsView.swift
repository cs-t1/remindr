import EventKit
import RemindrCore
import SwiftUI

struct SettingsView: View {
    var body: some View {
        TabView {
            GeneralSettings().tabItem { Label("General", systemImage: "gearshape") }
            CalendarSettings().tabItem { Label("Calendars", systemImage: "calendar") }
            QuickScheduleSettings().tabItem { Label("Quick schedules", systemImage: "calendar.badge.plus") }
            HermesSettings().tabItem { Label("Hermes", systemImage: "sparkles") }
        }
        .frame(width: 520)
        .padding(20)
    }
}

private struct GeneralSettings: View {
    @Environment(Store.self) private var store

    var body: some View {
        @Bindable var store = store
        Form {
            Picker("Heads-up before events", selection: $store.prefs.leadMinutes) {
                Text("Off").tag(0)
                ForEach([2, 5, 10, 15], id: \.self) { Text("\($0) minutes").tag($0) }
            }
            Toggle("Read 3/12 as 3 December (day first)", isOn: $store.prefs.dayFirst)
            Toggle("Show the floating timer at launch", isOn: $store.prefs.floatingTimer)
            Text("Heads-ups come as notifications, so remindr doesn't need to stay open for them. Events and to-dos come from the accounts in System Settings › Internet Accounts.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
        .formStyle(.grouped)
    }
}

private struct CalendarSettings: View {
    @Environment(Store.self) private var store

    var body: some View {
        @Bindable var store = store
        Form {
            Section("Show") {
                if store.calendars.isEmpty {
                    Text("No calendars yet. Add your Nextcloud (CalDAV) account in System Settings › Internet Accounts, with Calendars and Reminders on.")
                    Button("Open Internet Accounts") { NSWorkspace.shared.open(URL(string: "x-apple.systempreferences:com.apple.Internet-Accounts-Settings.extension")!) }
                }
                ForEach(store.calendars, id: \.calendarIdentifier) { c in
                    Toggle(isOn: Binding(
                        get: { !store.prefs.hiddenCalendars.contains(c.calendarIdentifier) },
                        set: { on in
                            if on { store.prefs.hiddenCalendars.remove(c.calendarIdentifier) } else { store.prefs.hiddenCalendars.insert(c.calendarIdentifier) }
                        }
                    )) {
                        HStack {
                            Circle().fill(Color(cg: c.cgColor)).frame(width: 9, height: 9)
                            Text(c.title)
                            Text(c.source?.title ?? "").foregroundStyle(.secondary)
                        }
                    }
                }
            }
            Section("New items") {
                Picker("Events go to", selection: $store.prefs.defaultCalendar) {
                    Text("System default").tag(String?.none)
                    ForEach(store.writableCalendars, id: \.calendarIdentifier) { Text($0.title).tag(String?.some($0.calendarIdentifier)) }
                }
                Picker("To-dos go to", selection: $store.prefs.defaultList) {
                    Text("System default").tag(String?.none)
                    ForEach(store.lists, id: \.calendarIdentifier) { Text($0.title).tag(String?.some($0.calendarIdentifier)) }
                }
                Text("Quick add sends #work to the calendar named Work.").font(.caption).foregroundStyle(.secondary)
            }
        }
        .formStyle(.grouped)
    }
}

private struct HermesSettings: View {
    @Environment(Store.self) private var store
    @State private var key = ""
    @State private var status: String?
    @State private var testing = false

    var body: some View {
        @Bindable var store = store
        Form {
            TextField("Server URL", text: $store.prefs.hermesURL, prompt: Text("https://eros.example:8642/v1"))
            SecureField("API key", text: $key, prompt: Text(store.hermesKey.isEmpty ? "API_SERVER_KEY" : "Saved in your keychain"))
            TextField("Conversation", text: $store.prefs.hermesConversation)
            HStack {
                Button("Save and test") {
                    if !key.isEmpty {
                        store.hermesKey = key
                        key = ""
                    }
                    testing = true
                    Task {
                        status = await store.testHermes()
                        testing = false
                    }
                }
                if testing { ProgressView().controlSize(.small) }
                if let status { Text(status).foregroundStyle(.secondary) }
            }
            Text("Use the same conversation name as on your phone to share one planning thread.").font(.caption).foregroundStyle(.secondary)
        }
        .formStyle(.grouped)
    }
}

private struct QuickScheduleSettings: View {
    @Environment(Store.self) private var store
    @State private var selection: UUID?

    var body: some View {
        @Bindable var store = store
        VStack(alignment: .leading, spacing: 12) {
            Text("Each one becomes a button in Plan. Hermes finds a free slot for it today, this week or this month.")
                .font(.callout)
                .foregroundStyle(.secondary)
            HStack(alignment: .top, spacing: 16) {
                VStack(spacing: 0) {
                    List(selection: $selection) {
                        ForEach(store.prefs.quickSchedules) { q in Text(q.name).tag(q.id) }
                            .onMove { store.prefs.quickSchedules.move(fromOffsets: $0, toOffset: $1) }
                    }
                    .frame(width: 170, height: 240)
                    HStack(spacing: 0) {
                        Button {
                            let q = QuickSchedule(name: "New session", minutes: 30)
                            store.prefs.quickSchedules.append(q)
                            selection = q.id
                        } label: { Image(systemName: "plus").frame(width: 24, height: 20) }
                        Button {
                            store.prefs.quickSchedules.removeAll { $0.id == selection }
                            selection = store.prefs.quickSchedules.first?.id
                        } label: { Image(systemName: "minus").frame(width: 24, height: 20) }
                        .disabled(selection == nil)
                        Spacer()
                    }
                    .buttonStyle(.borderless)
                    .padding(4)
                }
                .background(.background)
                .clipShape(RoundedRectangle(cornerRadius: 6))
                if let i = store.prefs.quickSchedules.firstIndex(where: { $0.id == selection }) {
                    QuickScheduleEditor(q: $store.prefs.quickSchedules[i], calendars: store.writableCalendars.map(\.title))
                } else {
                    Text("Pick one to edit it, or press + to add one.").foregroundStyle(.secondary).frame(maxWidth: .infinity, minHeight: 240)
                }
            }
        }
        .onAppear { selection = selection ?? store.prefs.quickSchedules.first?.id }
    }
}

private struct QuickScheduleEditor: View {
    @Binding var q: QuickSchedule
    let calendars: [String]

    var body: some View {
        Form {
            TextField("Name", text: $q.name)
            Stepper(value: $q.minutes, in: 5...480, step: 5) { Text(q.flexible ? "At least \(q.minutes) min" : "\(q.minutes) min") }
            Toggle("Longer if there's room", isOn: $q.flexible)
            if q.flexible {
                Picker("Up to", selection: $q.maxMinutes) {
                    Text("No limit").tag(Int?.none)
                    ForEach([30, 45, 60, 90, 120, 180, 240].filter { $0 > q.minutes }, id: \.self) { Text("\($0) min").tag(Int?.some($0)) }
                }
            }
            Picker("Energy", selection: $q.energy) {
                Text("Any time").tag(Energy?.none)
                ForEach(Energy.allCases, id: \.self) { Text("\($0.emoji) \($0.label)").tag(Energy?.some($0)) }
            }
            Picker("Calendar", selection: $q.calendar) {
                Text("Hermes picks").tag(String?.none)
                ForEach(calendars, id: \.self) { Text($0).tag(String?.some($0)) }
            }
        }
        .formStyle(.grouped)
        .frame(minHeight: 240)
    }
}
