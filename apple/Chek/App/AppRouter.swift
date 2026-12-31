import Foundation
import Observation

/// The app's top-level sections.
enum AppTab: Hashable {
    case home, library, browse, search
    /// A server of its own in the iPad sidebar, where there's room to put
    /// each one a tap away.
    case server(UUID)
}

/// A screen pushed onto a tab's navigation stack.
enum Route: Hashable {
    case server(UUID)
    case serverLibrary(UUID, ChekAPI.Library)
    /// `count` is how many books the library says it has, known before any load.
    case series(UUID, seriesID: Int64, title: String, count: Int)
    /// A source's series, searchable: the server and the installed extension.
    case source(UUID, ChekAPI.InstalledExtension)
    case sourceSeries(UUID, source: String, seriesID: String, title: String)
    /// The extensions a server offers, to install and update.
    case extensions(UUID)
    /// New chapters across every followed series.
    case updates

    /// The shared library the screen is about, if it's about one.
    var account: UUID? {
        switch self {
        case .server(let account), .serverLibrary(let account, _), .series(let account, _, _, _),
             .source(let account, _), .sourceSeries(let account, _, _, _), .extensions(let account):
            account
        case .updates:
            nil
        }
    }
}

/// Something shown in a sheet over the whole app.
enum AppSheet: Identifiable, Hashable {
    case settings
    case addServer
    /// Signing back in to an account whose session ended.
    case signIn(UUID)
    /// Signing in to an account's library as someone else.
    case changeUser(UUID)

    var id: Self { self }
}

/// Owns where you are in the app: the selected tab, each tab's stack, any
/// sheet and the open reader. Everything that moves you around, from a tap
/// to a file opened from another app, goes through here.
@MainActor
@Observable
final class AppRouter {
    var tab: AppTab = .home
    var homePath: [Route] = []
    var browsePath: [Route] = []
    var searchPath: [Route] = []
    /// Each server tab's own stack, by server.
    var serverPaths: [UUID: [Route]] = [:]
    var sheet: AppSheet?
    /// The publication open in the reader.
    var reading: ReadingItem?
    /// Whether the file picker for adding books is showing.
    var isImportingFiles = false
    /// A server publication being prepared to open, for showing progress
    /// on the cover you tapped.
    private(set) var opening: PublicationRef?
    /// Why the last server publication couldn't open.
    var openingFailure: OpeningFailure?
    /// What was being opened when a sign-in was needed, opened again once
    /// you've signed in rather than making you find it a second time.
    private(set) var pendingAfterSignIn: PendingOpen?

    func open(_ item: ReadingItem) {
        sheet = nil
        reading = item
    }

    /// Someone else signed in to `account`, so screens deep in its library
    /// go back to its top, where what they see is asked for again.
    func serverUserChanged(_ account: UUID) {
        serverPaths[account] = nil
        if let index = browsePath.firstIndex(of: .server(account)) {
            browsePath.removeSubrange(browsePath.index(after: index)...)
        }
    }

    /// A server is gone, so nothing points at it any more: its tab, if
    /// selected, gives way to Browse, its stack goes, and its screens leave
    /// the other tabs' stacks.
    func serverRemoved(_ account: UUID) {
        serverPaths[account] = nil
        if tab == .server(account) {
            tab = .browse
        }
        homePath.removeAll { $0.account == account }
        browsePath.removeAll { $0.account == account }
        searchPath.removeAll { $0.account == account }
    }

    /// Pushes `route` onto the selected tab's stack, as a tapped shelf
    /// header does. Library has no stack and no shelves, so nothing
    /// pushes from it.
    func push(_ route: Route) {
        switch tab {
        case .home: homePath.append(route)
        case .browse: browsePath.append(route)
        case .search: searchPath.append(route)
        case .library: break
        case .server(let account): serverPaths[account, default: []].append(route)
        }
    }

    /// Goes to `route` on Home, over whatever is open, as a tapped
    /// notification does.
    func show(_ route: Route) {
        sheet = nil
        reading = nil
        tab = .home
        homePath = [route]
    }

    /// Opens a server publication once ``ServerSync`` has it ready. A second
    /// tap while one is opening is ignored.
    func open(_ publication: RemotePublication, using sync: ServerSync) {
        guard opening == nil else { return }
        opening = publication.ref
        Task {
            defer { opening = nil }
            do {
                open(try await sync.readingItem(for: publication))
            } catch {
                let needsSignIn = sync.isSignedOut(of: publication.server)
                openingFailure = OpeningFailure(error: DisplayError(error), signIn: needsSignIn ? publication.server : nil)
                if needsSignIn { pendingAfterSignIn = .publication(publication) }
            }
        }
    }

    /// Opens a chapter from one of a server's sources. A comic opens at
    /// once and the reader fetches its pages; a book is looked up first. A
    /// second tap while one is opening is ignored.
    func open(_ chapter: SourceChapterRef, using sync: ServerSync) {
        guard opening == nil else { return }
        opening = chapter.ref
        Task {
            defer { opening = nil }
            do {
                open(try await sync.readingItem(for: chapter))
            } catch {
                let needsSignIn = sync.isSignedOut(of: chapter.server)
                openingFailure = OpeningFailure(error: DisplayError(error), signIn: needsSignIn ? chapter.server : nil)
                if needsSignIn { pendingAfterSignIn = .chapter(chapter) }
            }
        }
    }

    /// Opens what a sign-in was needed for, now that it's done.
    func resumePendingOpen(using sync: ServerSync) {
        guard let pending = pendingAfterSignIn else { return }
        pendingAfterSignIn = nil
        switch pending {
        case .publication(let publication): open(publication, using: sync)
        case .chapter(let chapter): open(chapter, using: sync)
        }
    }

    func dropPendingOpen() {
        pendingAfterSignIn = nil
    }

    func closeReader() {
        reading = nil
    }

    /// Shows the file picker, from wherever you asked to add books.
    func addBooks() {
        isImportingFiles = true
    }
}

/// Why a server publication couldn't open, and the server to sign in to
/// when signing in again is what would fix it.
struct OpeningFailure: Hashable {
    var error: DisplayError
    var signIn: UUID?
}

/// Something that was being opened when a sign-in got in the way.
enum PendingOpen {
    case publication(RemotePublication)
    case chapter(SourceChapterRef)
}
