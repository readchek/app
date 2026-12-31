import SwiftData
import SwiftUI

/// The tabs, and everything presented over them.
struct RootView: View {
    @Environment(AppRouter.self) private var router
    @Environment(LibraryStore.self) private var library
    @Namespace private var readerTransition
    /// Followed series, for the count of new chapters on the Home
    /// tab, so there's a sign of them from anywhere in the app.
    @Query private var follows: [FollowedSeries]
    @Query(sort: \ServerAccount.sortIndex) private var accounts: [ServerAccount]
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(SiteUpdates.self) private var siteUpdates

    var body: some View {
        @Bindable var router = router
        let newChapters = follows.reduce(0) { $0 + $1.unseenChapterIDs.count }
        TabView(selection: $router.tab) {
            Tab("Home", systemImage: "house", value: AppTab.home) {
                HomeView()
            }
            .badge(newChapters)
            Tab("Library", systemImage: "books.vertical", value: AppTab.library) {
                LibraryView()
            }
            Tab("Shared", systemImage: "person.2", value: AppTab.browse) {
                BrowseView()
            }
            // Site updates waiting, for libraries that don't install them
            // by themselves.
            .badge(siteUpdates.total)
            Tab(value: AppTab.search, role: .search) {
                SearchView()
            }
            // Each shared library is a tab in the iPad sidebar, so its shelves
            // are one tap away there. A compact tab bar has no room, and
            // hiding a section from it still pushes Search into More, so
            // the section only exists where the sidebar does.
            if sizeClass == .regular {
                TabSection("Shared Libraries") {
                    ForEach(accounts) { account in
                        Tab(account.name, systemImage: account.id == DemoMode.accountID ? "sparkles" : "building.columns", value: AppTab.server(account.id)) {
                            ServerTab(account: account)
                        }
                    }
                }
            }
        }
        .tabViewStyle(.sidebarAdaptable)
        .tabBarMinimizeBehavior(.onScrollDown)
        .nowReadingAccessory()
        .environment(\.readerTransition, readerTransition)
        .fullScreenCover(item: $router.reading) { item in
            ReaderHost(item: item)
                .navigationTransition(.zoom(sourceID: item.ref, in: readerTransition))
        }
        .sheet(item: $router.sheet) { sheet in
            switch sheet {
            case .settings:
                SettingsView()
            case .addServer:
                AddServerView()
            case .signIn(let account):
                SignInView(account: account)
            case .changeUser(let account):
                SignInView(account: account, isChangingUser: true)
            }
        }
        .onOpenURL { url in
            // Files opened from other apps are added to the library.
            guard url.isFileURL else { return }
            // They have to be seen arriving, whatever was on screen.
            router.sheet = nil
            router.closeReader()
            router.tab = .library
            library.importBooks(from: [url])
        }
        .fileImporter(isPresented: $router.isImportingFiles, allowedContentTypes: BookImporter.contentTypes, allowsMultipleSelection: true) { result in
            switch result {
            case .success(let urls):
                router.tab = .library
                library.importBooks(from: urls)
            case .failure(let error):
                library.failures.append(ImportFailure(fileName: String(localized: "Files"), error: DisplayError(error)))
            }
        }
        .importFailureAlert()
        .downloadFailureAlert()
        .appUpdateNotice()
        .openingFailureAlert()
        .syncTriggers()
        .appTheme()
    }
}

/// One server's screen as a tab of its own, with its own stack.
private struct ServerTab: View {
    let account: ServerAccount
    @Environment(AppRouter.self) private var router

    var body: some View {
        @Bindable var router = router
        NavigationStack(path: Binding(
            get: { router.serverPaths[account.id] ?? [] },
            set: { router.serverPaths[account.id] = $0 }
        )) {
            ServerHomeView(account: account.id)
                .routeDestinations()
        }
    }
}

/// Starts the reader with the current reading settings. Split out so the
/// root view doesn't depend on them.
private struct ReaderHost: View {
    let item: ReadingItem
    @Environment(ReaderSettings.self) private var settings

    var body: some View {
        ReaderScreen(item: item, preferences: settings.preferences(for: item.settingsKey))
    }
}

extension EnvironmentValues {
    /// The namespace covers zoom out of when a publication opens. Nil
    /// outside the app's root, where there's nothing to zoom to.
    @Entry var readerTransition: Namespace.ID?
}

extension View {
    /// Marks this view as where `ref` zooms out of when it opens.
    func readerTransitionSource(_ ref: PublicationRef) -> some View {
        modifier(ReaderTransitionSource(ref: ref))
    }
}

private struct ReaderTransitionSource: ViewModifier {
    let ref: PublicationRef
    @Environment(\.readerTransition) private var namespace

    func body(content: Content) -> some View {
        if let namespace {
            content.matchedTransitionSource(id: ref, in: namespace)
        } else {
            content
        }
    }
}

extension View {
    /// Explains why a server publication couldn't open.
    fileprivate func openingFailureAlert() -> some View {
        modifier(OpeningFailureAlert())
    }
}

/// Split out so the root view doesn't redraw when opening fails.
private struct OpeningFailureAlert: ViewModifier {
    @Environment(AppRouter.self) private var router

    func body(content: Content) -> some View {
        content.alert(
            router.openingFailure?.error.title ?? "",
            isPresented: Binding { router.openingFailure != nil } set: { if !$0 { router.openingFailure = nil } },
            presenting: router.openingFailure
        ) { failure in
            if let account = failure.signIn {
                Button("Sign In") { router.sheet = .signIn(account) }
                Button("Not Now", role: .cancel) { router.dropPendingOpen() }
            } else {
                Button("OK") {}
            }
        } message: { failure in
            if let message = failure.error.message {
                Text(message)
            }
        }
    }
}
