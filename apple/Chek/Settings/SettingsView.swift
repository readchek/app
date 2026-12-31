import SwiftData
import SwiftUI
import UserNotifications

/// App settings: reading defaults and information about Chek.
struct SettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(AppearanceSettings.self) private var appearance

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    NavigationLink {
                        ReaderAppearanceForm()
                            .navigationTitle("Reading")
                            .navigationBarTitleDisplayMode(.inline)
                    } label: {
                        Label("Reading", systemImage: "textformat.size")
                    }
                    Toggle(isOn: Binding {
                        appearance.looksLikeChibiManga
                    } set: { on in
                        Task { await appearance.setLooksLikeChibiManga(on) }
                    }) {
                        Label("Chibi Manga Look", systemImage: "cat")
                    }
                } footer: {
                    Text("Chibi Manga’s green and its cat on your Home Screen.")
                }
                NewChapterAlertsSection()
                ServersSection()
                StorageSection()
                DemoSection()
                Section {
                    LabeledContent("Version", value: Bundle.main.versionDescription)
                    Link(destination: URL(string: "https://chek.page")!) {
                        Label("chek.page", systemImage: "safari")
                    }
                    // Straight to the bug form, with the version and device
                    // filled in. The footer keeps email for anyone without
                    // a GitHub account.
                    Link(destination: ProblemReport.url(version: Bundle.main.versionDescription, device: ProblemReport.currentDevice, system: ProblemReport.currentSystem)) {
                        Label("Report a Problem", systemImage: "exclamationmark.bubble")
                    }
                    Link(destination: URL(string: "https://chek.page/privacy")!) {
                        Label("Privacy Policy", systemImage: "hand.raised")
                    }
                } header: {
                    Text("About")
                } footer: {
                    Text("Chek replaces Chibi Manga. To report a problem by email instead, write to support@chek.page.")
                }
            }
            .navigationTitle("Settings")
            // Sheets keep their titles inline, as Books' do.
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Done", role: .confirm) {
                        dismiss()
                    }
                    .filledButtonTint()
                }
            }
        }
    }
}

private extension Bundle {
    var versionDescription: String {
        let version = object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "?"
        let build = object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"
        return "\(version) (\(build))"
    }
}

/// The demo: a temporary connection to the public demo server, with
/// sample publications of every kind Chek reads.
private struct DemoSection: View {
    @Environment(ServerStore.self) private var servers
    @Environment(AppRouter.self) private var router

    var body: some View {
        Section {
            if servers.isDemo {
                Button("Close Sample Library") {
                    Task {
                        await servers.endDemo()
                        router.serverRemoved(DemoMode.accountID)
                    }
                }
            } else {
                TryDemoButton()
            }
        } header: {
            Text("Sample Library")
        } footer: {
            Text(servers.isDemo
                ? "The sample library is removed when you close Chek."
                : "Browse free books and comics to see what Chek can do. The sample library is removed when you close Chek.")
        }
    }
}

/// Whether new chapters in followed series are announced, which iOS
/// decides, with the way to change it.
private struct NewChapterAlertsSection: View {
    @State private var status: UNAuthorizationStatus?
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Section {
            LabeledContent {
                switch status {
                case .authorized, .provisional, .ephemeral:
                    Text("On")
                case .denied:
                    Text("Off")
                case .notDetermined, nil:
                    // Not asked yet reads as off; the button under it is
                    // the way on.
                    Text("Off")
                @unknown default:
                    Text("Off")
                }
            } label: {
                Label("New Chapter Notifications", systemImage: "bell.badge")
            }
            if status == .notDetermined {
                Button("Turn On Notifications") {
                    Task {
                        await FollowNotifications.askIfNeeded()
                        await refresh()
                    }
                }
            } else if status != nil, let url = URL(string: UIApplication.openNotificationSettingsURLString) {
                Link("Notification Settings", destination: url)
            }
        } header: {
            Text("Following")
        } footer: {
            Text("Chek checks for new chapters in series you follow a few times a day and notifies you.")
        }
        .task { await refresh() }
        .onChange(of: scenePhase) { _, phase in
            // Back from the Settings app, where it may have changed.
            if phase == .active {
                Task { await refresh() }
            }
        }
    }

    private func refresh() async {
        status = await UNUserNotificationCenter.current().notificationSettings().authorizationStatus
    }
}

/// Your shared libraries, with signing out and removing each one.
private struct ServersSection: View {
    @Query(sort: \ServerAccount.sortIndex) private var accounts: [ServerAccount]
    @Environment(AppRouter.self) private var router

    var body: some View {
        Section {
            ForEach(accounts) { account in
                NavigationLink {
                    ServerAccountForm(account: account)
                } label: {
                    ServerRow(account: account)
                }
            }
            Button("Add Shared Library", systemImage: "plus") {
                router.sheet = .addServer
            }
        } header: {
            Text("Shared Libraries")
        }
    }
}

private struct ServerAccountForm: View {
    let account: ServerAccount
    @Environment(ServerStore.self) private var servers
    @Environment(AppRouter.self) private var router
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var isConfirmingRemoval = false

    private var isDemo: Bool { account.id == DemoMode.accountID }

    var body: some View {
        Form {
            Section {
                if isDemo {
                    LabeledContent("Name", value: account.name)
                } else {
                    LabeledContent("Name") {
                        TextField("Name", text: $name)
                            .multilineTextAlignment(.trailing)
                            .onSubmit { servers.rename(account, to: name) }
                    }
                }
                LabeledContent("Address", value: account.baseURL.absoluteString)
                LabeledContent("User Name", value: account.userName)
            }
            ContentRatingsSection(account: account)
            if !isDemo {
                SiteUpdatesSection(account: account)
            }
            if isDemo {
                // The demo has one way out, not a sign-out and a removal
                // that would need its public password to undo.
                Section {
                    Button("Close Sample Library") {
                        Task {
                            await servers.endDemo()
                            dismiss()
                        }
                    }
                } footer: {
                    Text("The sample library is removed when you close Chek.")
                }
            } else {
                Section {
                    if servers.state(of: account.id) == .signedIn {
                        Button("Change User") {
                            router.sheet = .changeUser(account.id)
                        }
                        Button("Sign Out") {
                            Task { await servers.signOut(account) }
                        }
                    } else {
                        Button("Sign In") {
                            router.sheet = .signIn(account.id)
                        }
                    }
                    Button("Remove Library", role: .destructive) {
                        isConfirmingRemoval = true
                    }
                } footer: {
                    Text("Removing it deletes its downloads from this device. Your reading positions are kept on the library.")
                }
            }
        }
        .navigationTitle(account.name)
        .navigationBarTitleDisplayMode(.inline)
        .onAppear { name = account.name }
        .onDisappear {
            if !isDemo {
                servers.rename(account, to: name)
            }
        }
        // The same question as the Shared tab asks, word for word.
        .confirmationDialog("Remove “\(account.name)”?", isPresented: $isConfirmingRemoval, titleVisibility: .visible) {
            Button("Remove Library", role: .destructive) {
                router.serverRemoved(account.id)
                Task {
                    await servers.remove(account)
                    dismiss()
                }
            }
        } message: {
            Text("Its downloads are deleted from this device. Your reading positions are kept on the library.")
        }
    }
}
