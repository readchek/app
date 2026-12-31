import SwiftData
import SwiftUI

/// What's on one server: where you are in it on any device, what's new,
/// and its libraries.
struct ServerHomeView: View {
    let account: UUID
    @Environment(ServerStore.self) private var servers
    @State private var model: ServerHomeModel?
    @State private var editing: ServerEdit?

    var body: some View {
        Group {
            if let server = servers.account(account) {
                ServerHomeContent(account: server, model: model)
                    .navigationTitle(server.name)
                    .toolbar {
                        ToolbarItem(placement: .primaryAction) {
                            Menu("More", systemImage: "ellipsis") {
                                ServerActions(account: server, editing: $editing)
                            }
                        }
                    }
                    .serverEditing($editing)
            } else {
                EmptyState("This library has been removed.", systemImage: "building.columns")
            }
        }
        // Signing back in, or in as someone else, loads the home again,
        // rather than leaving what failed or someone else's shelves on screen.
        .task(id: LoadKey(account: account, isSignedIn: servers.state(of: account) == .signedIn, user: servers.account(account)?.userName)) {
            let model = model ?? ServerHomeModel(account: account, servers: servers)
            self.model = model
            await model.load()
        }
    }

    private struct LoadKey: Hashable {
        var account: UUID
        var isSignedIn: Bool
        var user: String?
    }
}

/// Loads a server's home in one go, so the sections appear together.
@MainActor
@Observable
final class ServerHomeModel {
    struct Content: Equatable {
        var continueReading: [RemotePublication]
        /// Where you are in each of ``continueReading`` as the server keeps
        /// it, for books this device hasn't opened.
        var serverStatuses: [Int64: ReadingStatus]
        /// Installed extensions, or nil on a server too old to have them.
        var sources: [ChekAPI.InstalledExtension]?
        var recentlyAdded: [RemotePublication]
        var libraries: [ChekAPI.Library]
        /// Whether you run this library and it has nothing in it yet.
        var isYoursToFill = false
    }

    private(set) var state: LoadState<Content> = .idle
    /// Why the last refresh failed while content from before still shows.
    private(set) var staleError: DisplayError?
    private let account: UUID
    private let servers: ServerStore

    init(account: UUID, servers: ServerStore) {
        self.account = account
        self.servers = servers
    }

    func load() async {
        if state.value == nil {
            state = .loading
        }
        let account = account
        do {
            var content = try await servers.request(account) { client throws(ChekError) in
                // They load side by side. `async let` loses the error
                // type, so it's restored for the store to see sign-outs.
                do {
                    async let libraries = client.libraries()
                    async let recent = client.recentlyAdded(cursor: nil)
                    async let reading = client.continueReading()
                    async let sources = client.installedExtensionsIfSupported()
                    // The demo account is shared, so what it's "reading"
                    // is other people's; your own places are on the device.
                    let readingItems = account == DemoMode.accountID ? [] : try await reading
                    return try await Content(
                        continueReading: readingItems.map { RemotePublication($0.publication, server: account) },
                        serverStatuses: Dictionary(readingItems.map { item in
                            let progress = item.progress.locator?.locations.totalProgression
                            return (item.publication.id, ReadingStatus(progress: progress, finished: false, opened: true))
                        }, uniquingKeysWith: { first, _ in first }),
                        sources: sources,
                        recentlyAdded: recent.items.map { RemotePublication($0, server: account) },
                        libraries: libraries
                    )
                } catch let error as ChekError {
                    throw error
                } catch {
                    throw .invalidResponse
                }
            }
            if content.libraries.isEmpty {
                let user = try? await servers.request(account) { client throws(ChekError) in try await client.currentUser() }
                content.isYoursToFill = user?.isAdmin ?? false
            }
            state = .loaded(content)
            staleError = nil
            await ServerHomeSnapshot(content).write(for: account)
        } catch {
            // What the server said last time stands in when it can't be
            // reached, so its libraries and sources stay reachable and
            // downloaded chapters can be read offline.
            if state.value == nil, let snapshot = await ServerHomeSnapshot.read(for: account) {
                state = .loaded(snapshot.content(server: account))
                staleError = DisplayError(error)
            } else if state.value == nil {
                state = .failed(DisplayError(error))
            } else {
                staleError = DisplayError(error)
            }
        }
    }
}

/// What a server's screen last showed, kept between launches.
nonisolated private struct ServerHomeSnapshot: Codable {
    var continueReading: [RemotePublication]
    var serverProgress: [Int64: Double?]
    var sources: [ChekAPI.InstalledExtension]?
    var recentlyAdded: [RemotePublication]
    var libraries: [ChekAPI.Library]
    /// Missing from answers kept by older builds.
    var isYoursToFill: Bool?

    init(_ content: ServerHomeModel.Content) {
        continueReading = content.continueReading
        serverProgress = content.serverStatuses.mapValues(\.progress)
        sources = content.sources
        recentlyAdded = content.recentlyAdded
        libraries = content.libraries
        isYoursToFill = content.isYoursToFill
    }

    func content(server: UUID) -> ServerHomeModel.Content {
        ServerHomeModel.Content(
            continueReading: continueReading,
            serverStatuses: serverProgress.mapValues { ReadingStatus(progress: $0, finished: false, opened: true) },
            sources: sources,
            recentlyAdded: recentlyAdded,
            libraries: libraries,
            isYoursToFill: isYoursToFill ?? false
        )
    }

    private static func url(for server: UUID) -> URL {
        URL.cachesDirectory.appending(path: "Servers/\(server.uuidString)/home.json")
    }

    @concurrent
    static func read(for server: UUID) async -> ServerHomeSnapshot? {
        guard let data = try? Data(contentsOf: url(for: server)) else { return nil }
        return try? JSONDecoder().decode(ServerHomeSnapshot.self, from: data)
    }

    @concurrent
    func write(for server: UUID) async {
        let url = Self.url(for: server)
        guard let data = try? JSONEncoder().encode(self) else { return }
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? data.write(to: url, options: .atomic)
    }
}

private struct ServerHomeContent: View {
    let account: ServerAccount
    let model: ServerHomeModel?
    @Environment(ServerStore.self) private var servers
    @Environment(AppRouter.self) private var router
    @Environment(Downloads.self) private var downloads
    @Query private var states: [RemoteReadingState]

    init(account: ServerAccount, model: ServerHomeModel?) {
        self.account = account
        self.model = model
        _states = Query(filter: RemoteReadingState.onServer(account.id))
    }

    var body: some View {
        if servers.state(of: account.id) == .signedOut {
            let kept = downloads.comics(on: account.id)
            let signedOut = EmptyState(
                "[Sign in](chek-action://signin) to \(account.name) to keep reading.",
                systemImage: "person.crop.circle.badge.exclamationmark",
                actions: ["signin": { router.sheet = .signIn(account.id) }]
            )
            if kept.isEmpty {
                signedOut
            } else {
                let statuses = ReadingStatuses(states)
                ScrollView {
                    VStack(spacing: 0) {
                        // Most of the screen, so it reads as the screen's
                        // state and not as a row above the shelf.
                        signedOut
                            .containerRelativeFrame(.vertical) { height, _ in height * 0.65 }
                        // What's on the device needs no session.
                        Shelf(title: "Downloaded", items: kept.map { servers.item($0, status: statuses[$0.id]) })
                            .padding(.bottom, Metrics.sectionSpacing)
                    }
                }
            }
        } else {
            switch model?.state ?? .idle {
            case .idle, .loading:
                // Shelves where the library's will be, so nothing jumps
                // when they arrive.
                ScrollView {
                    VStack(alignment: .leading, spacing: Metrics.sectionSpacing) {
                        ForEach(0..<2, id: \.self) { _ in
                            PlaceholderShelf(showsHeading: true)
                        }
                    }
                    .padding(.vertical, 12)
                }
                .scrollDisabled(true)
            case .failed(let error):
                FailureState(error: error) {
                    await model?.load()
                }
            case .loaded(let content):
                let statuses = ReadingStatuses(states)
                // A plain list: shelves are rows without separators, and
                // collections and sites are ordinary rows, so the system
                // draws them and they match every other list.
                List {
                    if let error = model?.staleError {
                        StaleNotice(error: error)
                            .listRowInsets(EdgeInsets(top: 8, leading: 0, bottom: 0, trailing: 0))
                            .listRowSeparator(.hidden)
                    }
                    if !content.continueReading.isEmpty {
                        Shelf(
                            title: "Continue Reading",
                            items: content.continueReading.map { servers.item($0, status: statuses[$0.id, or: content.serverStatuses[$0.id]]) },
                            isFeatured: true
                        )
                        .shelfRow()
                    }
                    if !content.recentlyAdded.isEmpty {
                        Shelf(title: "Recently Added", items: content.recentlyAdded.map { servers.item($0, status: statuses[$0.id]) })
                            .shelfRow()
                    }
                    let kept = downloads.comics(on: account.id)
                    if !kept.isEmpty {
                        // Comics kept on the device, there to open
                        // whether or not the server answers.
                        Shelf(title: "Downloaded", items: kept.map { servers.item($0, status: statuses[$0.id, or: content.serverStatuses[$0.id]]) })
                            .shelfRow()
                    }
                    SectionHeader(title: "Collections")
                        .headerRow()
                    if content.libraries.isEmpty, content.isYoursToFill {
                        // Whoever runs the library is the one to add some, so
                        // telling them to ask themselves would lead nowhere.
                        Text("This library is empty. [Add a folder of books](chek-action://admin) on its web page, and they appear here.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .listRowSeparator(.hidden)
                            .environment(\.openURL, OpenURLAction { _ in .systemAction(account.baseURL.appending(path: "admin")) })
                    } else if content.libraries.isEmpty {
                        // A reader starts with no libraries until the
                        // admin shares some, which the server can't say
                        // more about.
                        Text("No collections are shared with you yet. Ask the library's administrator for access.")
                            .font(.subheadline)
                            .foregroundStyle(.secondary)
                            .listRowSeparator(.hidden)
                    }
                    ForEach(content.libraries) { library in
                        NavigationLink(value: Route.serverLibrary(account.id, library)) {
                            Label(library.name, systemImage: "books.vertical")
                        }
                    }
                    // The sample library can't add sites, so an empty
                    // section there would lead nowhere.
                    if let sources = content.sources, !(sources.isEmpty && account.id == DemoMode.accountID) {
                        SourcesSection(account: account.id, sources: sources)
                    }
                }
                .listStyle(.plain)
                .animation(.default, value: model?.staleError)
                .refreshable {
                    await model?.load()
                }
            }
        }
    }
}
