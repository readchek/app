import ChekReader
import Foundation
import Observation
import SwiftData
import UIKit

/// Owns the servers you've connected: adding and removing them, signing in
/// and out, and the client each one is read through.
///
/// Every request to a server goes through ``request(_:_:)``, so a session
/// that ends anywhere in the app marks its account as signed out in one place.
@MainActor
@Observable
final class ServerStore {
    enum ConnectionState: Equatable {
        case signedIn
        case signedOut
    }

    /// Accounts whose session ended. Every other account is signed in.
    private(set) var signedOut: Set<UUID> = []
    /// Goes up whenever the content ratings of any server change, so
    /// screens that list a source's series ask again.
    private(set) var contentRatingsRevision = 0
    /// Told when what was kept for a server goes, on removal or when
    /// someone else signs in to it, so other stores drop theirs too.
    @ObservationIgnored var onForget: ((UUID) -> Void)?

    private let context: ModelContext
    private let keychain: Keychain
    /// Clients by account, made once per token so views can compare them.
    @ObservationIgnored private var clients: [UUID: ChekClient] = [:]

    init(context: ModelContext, keychain: Keychain = .serverTokens) {
        self.context = context
        self.keychain = keychain
        forgetDemo()
        for account in accounts() where keychain.token(for: account.id) == nil {
            signedOut.insert(account.id)
        }
        removeOrphanedReadingStates()
    }

    // MARK: - Demo

    /// Whether the demo server is connected. Stored, so views showing the
    /// banner redraw when it starts and ends.
    private(set) var isDemo = false

    /// Connects the demo server, as a temporary account.
    func startDemo() async throws(DisplayError) {
        if isDemo { return }
        let session = try await signIn(at: try await locate([DemoMode.baseURL]), name: DemoMode.user, password: DemoMode.password)
        let account = ServerAccount(
            id: DemoMode.accountID,
            kind: .chek,
            name: DemoMode.name,
            baseURL: DemoMode.baseURL,
            userName: session.user.name,
            userID: session.user.id,
            sortIndex: (accounts().map(\.sortIndex).max() ?? -1) + 1
        )
        context.insert(account)
        try? context.save()
        keep(session, for: account)
        isDemo = true
    }

    /// Ends the demo, forgetting the account and everything kept for it.
    func endDemo() async {
        guard let account = account(DemoMode.accountID) else { return }
        await remove(account)
    }

    /// The demo doesn't survive a relaunch: whatever a previous run left
    /// of it goes before the accounts are read.
    private func forgetDemo() {
        guard let account = account(DemoMode.accountID) else { return }
        let id = account.id
        keychain.removeToken(for: id)
        for state in (try? context.fetch(FetchDescriptor<RemoteReadingState>(predicate: #Predicate { $0.serverID == id }))) ?? [] {
            context.delete(state)
        }
        for state in (try? context.fetch(FetchDescriptor<SourceReadingState>(predicate: #Predicate { $0.serverID == id }))) ?? [] {
            context.delete(state)
        }
        for follow in (try? context.fetch(FetchDescriptor<FollowedSeries>(predicate: #Predicate { $0.serverID == id }))) ?? [] {
            context.delete(follow)
        }
        context.delete(account)
        try? context.save()
        try? FileManager.default.removeItem(at: ServerFiles.folder(for: id))
        // Downloads and kept listings go when their stores start, which
        // drop whatever belongs to a server that's no longer here.
    }

    /// Places kept for servers that are no longer connected. Older builds
    /// removed servers with a batch delete that could leave these behind.
    private func removeOrphanedReadingStates() {
        let servers = Set(accounts().map(\.id))
        let states = (try? context.fetch(FetchDescriptor<RemoteReadingState>())) ?? []
        let orphans = states.filter { !servers.contains($0.serverID) }
        let sourceStates = (try? context.fetch(FetchDescriptor<SourceReadingState>())) ?? []
        let sourceOrphans = sourceStates.filter { !servers.contains($0.serverID) }
        guard !orphans.isEmpty || !sourceOrphans.isEmpty else { return }
        for state in orphans {
            context.delete(state)
        }
        for state in sourceOrphans {
            context.delete(state)
        }
        try? context.save()
    }

    func state(of account: UUID) -> ConnectionState {
        signedOut.contains(account) ? .signedOut : .signedIn
    }

    func accounts() -> [ServerAccount] {
        (try? context.fetch(FetchDescriptor<ServerAccount>(sortBy: [SortDescriptor(\.sortIndex)]))) ?? []
    }

    func account(_ id: UUID) -> ServerAccount? {
        var descriptor = FetchDescriptor<ServerAccount>(predicate: #Predicate { $0.id == id })
        descriptor.fetchLimit = 1
        return try? context.fetch(descriptor).first
    }

    /// The client for `account`, or nil while it's signed out.
    func client(for account: UUID) -> ChekClient? {
        if let client = clients[account] {
            return client
        }
        guard !signedOut.contains(account),
              let server = self.account(account),
              let token = keychain.token(for: account)
        else { return nil }
        let client = ChekClient(baseURL: server.baseURL, token: token)
        clients[account] = client
        return client
    }

    /// Runs `operation` against `account`'s server, marking the account
    /// signed out if the server says its session ended.
    func request<Value>(_ account: UUID, _ operation: (ChekClient) async throws(ChekError) -> Value) async throws(ChekError) -> Value {
        guard let client = client(for: account) else { throw .unauthorized }
        do {
            return try await operation(client)
        } catch .unauthorized {
            sessionEnded(account)
            throw .unauthorized
        }
    }

    /// The cover of `publication`: the one saved with its download, else
    /// fetched with `account`'s credentials. Signed out, the request can
    /// only fail, but the copy on disk from last time still shows.
    func cover(of publication: Int64, on account: UUID) -> CoverSource {
        let saved = PublicationFiles.cover(of: publication, on: account)
        if FileManager.default.fileExists(atPath: saved.path(percentEncoded: false)) {
            return .file(saved)
        }
        guard let client = client(for: account) ?? self.account(account).map({ ChekClient(baseURL: $0.baseURL, token: "") }) else {
            return .none
        }
        return .remote(key: "server/\(account.uuidString)/\(publication)/cover", request: client.coverRequest(of: publication))
    }

    // MARK: - Connecting

    /// Signs in to the Chek server at `address` and remembers it.
    /// `displayName` is what the server is called in Chek; when empty it
    /// starts as the server's host name.
    func connect(address: String, displayName: String = "", name: String, password: String) async throws(DisplayError) -> ServerAccount {
        // Trimmed as the server does, so a stray space can't add the same
        // person's library twice.
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        let baseURL = try await locate(Self.addresses(from: address))
        if let existing = accounts().first(where: { $0.baseURL == baseURL && $0.userName.caseInsensitiveCompare(name) == .orderedSame }) {
            try await signIn(existing, as: name, password: password)
            return existing
        }
        let session = try await signIn(at: baseURL, name: name, password: password)
        let account = ServerAccount(
            kind: .chek,
            name: displayName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
                ? baseURL.host() ?? baseURL.absoluteString
                : displayName.trimmingCharacters(in: .whitespacesAndNewlines),
            baseURL: baseURL,
            userName: session.user.name,
            userID: session.user.id,
            sortIndex: (accounts().map(\.sortIndex).max() ?? -1) + 1
        )
        context.insert(account)
        try? context.save()
        keep(session, for: account)
        return account
    }

    /// Signs in to `account`'s server as `name`, keeping the library where
    /// it is in your list. Signing in as the same person again keeps your
    /// places and downloads. Signing in as someone else drops what was kept
    /// on this device for the person before, since it's theirs, not yours.
    func signIn(_ account: ServerAccount, as name: String, password: String) async throws(DisplayError) {
        let name = name.trimmingCharacters(in: .whitespacesAndNewlines)
        if let other = otherAccount(on: account, named: name) {
            throw Self.alreadyAdded(as: name, in: other)
        }
        let baseURL = try await locate([account.baseURL])
        let session = try await signIn(at: baseURL, name: name, password: password)
        // The server's own spelling, in case it matches names loosely.
        if let other = otherAccount(on: account, named: session.user.name) {
            await ChekClient(baseURL: baseURL, token: session.token).signOut()
            throw Self.alreadyAdded(as: session.user.name, in: other)
        }
        // Taken before the new session replaces it, so it can be ended.
        let previous = client(for: account.id)
        if Self.isSomeoneElse(session.user, thanID: account.userID, named: account.userName) {
            forgetKept(for: account.id)
            account.userName = session.user.name
            account.userID = session.user.id
            try? context.save()
            contentRatingsChanged(on: account.id)
        }
        // Where it answers now, if it has since moved to https://.
        if account.baseURL != baseURL {
            account.baseURL = baseURL
            try? context.save()
        }
        keep(session, for: account)
        await previous?.signOut()
    }

    /// Whether `user` is a different person from the one an account was
    /// signed in as. Accounts from older builds may have no user id, so the
    /// name decides for those.
    nonisolated static func isSomeoneElse(_ user: ChekAPI.User, thanID id: Int64?, named name: String) -> Bool {
        if let id {
            return user.id != id
        }
        return user.name.caseInsensitiveCompare(name) != .orderedSame
    }

    /// Another entry for the same server, signed in as `name`.
    private func otherAccount(on account: ServerAccount, named name: String) -> ServerAccount? {
        accounts().first {
            $0.id != account.id && $0.baseURL == account.baseURL && $0.userName.caseInsensitiveCompare(name) == .orderedSame
        }
    }

    private static func alreadyAdded(as name: String, in other: ServerAccount) -> DisplayError {
        DisplayError(
            title: String(localized: "Already Added"),
            message: String(localized: "You're signed in as \(name) in “\(other.name)”.")
        )
    }

    /// Stores a new session's token, and makes its client straight away so
    /// the session works even if the Keychain refuses the token, as it does
    /// in builds without signing.
    private func keep(_ session: ChekAPI.Session, for account: ServerAccount) {
        keychain.setToken(session.token, for: account.id)
        clients[account.id] = ChekClient(baseURL: account.baseURL, token: session.token)
        signedOut.remove(account.id)
    }

    func signOut(_ account: ServerAccount) async {
        let client = client(for: account.id)
        sessionEnded(account.id)
        await client?.signOut()
    }

    /// Forgets the server, your places in it and anything downloaded from it.
    func remove(_ account: ServerAccount) async {
        let id = account.id
        // Gone from the device first, so it leaves the list at once; ending
        // the session on the server can wait for the network.
        let client = client(for: id)
        sessionEnded(id)
        forgetKept(for: id)
        context.delete(account)
        try? context.save()
        signedOut.remove(id)
        if id == DemoMode.accountID {
            isDemo = false
        }
        await client?.signOut()
    }

    /// Drops your places, follows and downloads from `id`'s server, leaving
    /// the account itself.
    private func forgetKept(for id: UUID) {
        // One by one: a batch delete doesn't reach `@Query`, so the
        // now-reading bar would keep showing a book that's no longer yours.
        let states = (try? context.fetch(FetchDescriptor<RemoteReadingState>(predicate: #Predicate { $0.serverID == id }))) ?? []
        for state in states {
            context.delete(state)
        }
        let sourceStates = (try? context.fetch(FetchDescriptor<SourceReadingState>(predicate: #Predicate { $0.serverID == id }))) ?? []
        for state in sourceStates {
            context.delete(state)
        }
        for follow in (try? context.fetch(FetchDescriptor<FollowedSeries>(predicate: #Predicate { $0.serverID == id }))) ?? [] {
            context.delete(follow)
        }
        try? context.save()
        try? FileManager.default.removeItem(at: ServerFiles.folder(for: id))
        onForget?(id)
    }

    /// Saves the order you arranged servers in.
    func reorder(_ accounts: [ServerAccount]) {
        for (index, account) in accounts.enumerated() where account.sortIndex != index {
            account.sortIndex = index
        }
        try? context.save()
    }

    func rename(_ account: ServerAccount, to name: String) {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        // A removed account has no context, and changing it would crash.
        guard !trimmed.isEmpty, trimmed != account.name, account.modelContext != nil else { return }
        account.name = trimmed
        try? context.save()
    }

    /// The server said `account`'s session ended, so its token is dropped
    /// and screens show it signed out until it signs in again.
    /// Notes that `account`'s content ratings changed. Searches on it were
    /// kept for a while under the old ratings, so the kept answers go, and
    /// screens listing series are told to ask again.
    func contentRatingsChanged(on account: UUID) {
        URLCache.shared.removeAllCachedResponses()
        contentRatingsRevision += 1
    }

    func sessionEnded(_ account: UUID) {
        keychain.removeToken(for: account)
        clients[account] = nil
        signedOut.insert(account)
    }

    private func signIn(at baseURL: URL, name: String, password: String) async throws(DisplayError) -> ChekAPI.Session {
        do {
            return try await ChekClient.signIn(at: baseURL, name: name, password: password, device: UIDevice.current.name)
        } catch .unauthorized {
            // A server nobody has set up yet refuses every password.
            if await ChekClient.needsSetup(at: baseURL) {
                throw DisplayError(
                    title: String(localized: "This Library Isn't Set Up Yet"),
                    message: String(localized: "Open \(baseURL.appending(path: "admin").absoluteString) in a browser to make its first account, then sign in here.")
                )
            }
            throw DisplayError(title: String(localized: "Incorrect User Name or Password"))
        } catch .server(status: 429, _) {
            throw DisplayError(title: String(localized: "Too Many Attempts"), message: String(localized: "Wait a minute, then try again."))
        } catch {
            throw DisplayError(error)
        }
    }

    /// The first of `addresses` a library answers at, or why none does. An
    /// address copied from a browser is often a page of the library's, so
    /// when something else answers there, those above it are tried too.
    func locate(_ addresses: [URL]) async throws(DisplayError) -> URL {
        var failure: DisplayError?
        var refusedCertificate: DisplayError?
        for address in addresses {
            var next: URL? = address
            while let candidate = next {
                do {
                    return try await Self.checkHealth(at: candidate)
                } catch {
                    let reason = DisplayError(connectingTo: candidate, error)
                    failure = failure ?? reason
                    if case .offline(let cause) = error {
                        // Says more than whatever http:// at the same address did.
                        if cause.isCertificate { refusedCertificate = refusedCertificate ?? reason }
                        next = nil
                    } else {
                        next = candidate.path().split(separator: "/").isEmpty ? nil : Self.serverRoot(of: candidate.deletingLastPathComponent())
                    }
                }
            }
        }
        throw refusedCertificate ?? failure
            ?? DisplayError(title: String(localized: "Check the Address"), message: String(localized: "Enter the address you were given, such as books.example.com."))
    }

    /// Checks `address`, once more if iOS stopped the first try to ask about
    /// the local network: that try fails while the question is still up.
    private static func checkHealth(at address: URL) async throws(ChekError) -> URL {
        do {
            return try await ChekClient.checkHealth(at: address)
        } catch .offline(let reason) where reason.code == .notConnectedToInternet {
            // Any name can lead home, so this isn't only for ones that look
            // local. An alert from iOS makes the app inactive until it's answered.
            try? await Task.sleep(for: .milliseconds(500))
            while UIApplication.shared.applicationState == .inactive, !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(200))
            }
            return try await ChekClient.checkHealth(at: address)
        }
    }

    /// The address to try first for what someone typed.
    static func baseURL(from address: String) -> URL? {
        addresses(from: address).first
    }

    /// The addresses to try for what someone typed, best first; none when it
    /// isn't an address. Without a scheme it's HTTPS, except on this machine
    /// or the local network, where servers usually run without TLS: there
    /// HTTP comes first and HTTPS second.
    static func addresses(from address: String) -> [URL] {
        let text = address.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty else { return [] }
        if text.contains("://") {
            return [URL(string: text, encodingInvalidCharacters: false).flatMap(serverRoot(of:))].compactMap(\.self)
        }
        let isLocal = isLocalNetwork(URLComponents(string: "https://" + text)?.host ?? "")
        return (isLocal ? ["http://", "https://"] : ["https://"])
            .compactMap { URL(string: $0 + text, encodingInvalidCharacters: false).flatMap(serverRoot(of:)) }
    }

    /// The server's own address, from any address on it: queries, trailing
    /// slashes and the admin page's path go, since an address is often
    /// copied from the browser.
    nonisolated static func serverRoot(of url: URL) -> URL? {
        guard var components = URLComponents(url: url, resolvingAgainstBaseURL: true),
              let scheme = components.scheme?.lowercased(), ["http", "https"].contains(scheme),
              let host = components.host, !host.isEmpty
        else { return nil }
        components.scheme = scheme
        let path = components.percentEncodedPath.split(separator: "/").prefix { $0 != "admin" }
        components.percentEncodedPath = path.map { "/" + $0 }.joined()
        components.query = nil
        components.fragment = nil
        return components.url
    }
}

/// Whether `host` is this machine or a private network address, judged
/// from the whole host rather than its prefix, so `localhost.example.com`
/// doesn't count. It has to match what iOS allows plain HTTP to, which
/// leaves out Tailscale's 100.64.0.0/10 and names ending in `.lan`.
nonisolated func isLocalNetwork(_ host: String) -> Bool {
    let host = host.lowercased().trimmingCharacters(in: ["[", "]"])
    if host == "localhost" || host == "::1" || host.hasSuffix(".local") {
        return true
    }
    if host.contains(":") {
        // IPv6: unique local (fc00::/7) and link-local (fe80::/10).
        return host.prefixMatch(of: /f[cd][0-9a-f]{2}:|fe[89ab][0-9a-f]:/) != nil
    }
    // A name with no dots, such as "nas", is one the home network gave it.
    if !host.contains("."), host.contains(where: { !$0.isNumber }) {
        return true
    }
    let parts = host.split(separator: ".", omittingEmptySubsequences: false).compactMap { UInt8($0) }
    guard parts.count == 4, host.split(separator: ".").count == 4 else { return false }
    switch (parts[0], parts[1]) {
    case (127, _), (10, _), (192, 168): return true
    case (172, 16...31): return true
    case (169, 254): return true
    default: return false
    }
}

/// Where files downloaded from servers are kept: a folder per account in
/// Caches, since they can always be fetched again.
nonisolated enum ServerFiles {
    static func folder(for account: UUID) -> URL {
        URL.cachesDirectory.appending(path: "Servers/\(account.uuidString)", directoryHint: .isDirectory)
    }

    static func file(for publication: Int64, format: String, account: UUID) -> URL {
        // The format comes from the server, so only letters and digits
        // reach the file name; anything else could step out of the folder.
        let safeFormat = String(format.lowercased().filter { $0.isASCII && ($0.isLetter || $0.isNumber) }.prefix(8))
        return folder(for: account).appending(path: "\(publication).\(safeFormat.isEmpty ? "bin" : safeFormat)")
    }
}
