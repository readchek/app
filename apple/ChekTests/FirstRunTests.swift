import ChekReader
import Foundation
import SwiftData
import Testing
@testable import Chek

/// What people type for a library on their own network, and what they're
/// told when it leads nowhere.
struct FirstRunTests {
    private func addresses(_ text: String) -> [String] {
        ServerStore.addresses(from: text).map(\.absoluteString)
    }

    @Test func homeServersGetHTTPFirstThenHTTPS() {
        #expect(addresses("192.168.1.20:8080") == ["http://192.168.1.20:8080", "https://192.168.1.20:8080"])
        #expect(addresses("nas:8080").first == "http://nas:8080")
        // iOS refuses plain HTTP to Tailscale's addresses.
        #expect(addresses("100.101.1.2:8080") == ["https://100.101.1.2:8080"])
        #expect(addresses("books.example.com") == ["https://books.example.com"])
        #expect(addresses("https://192.168.1.20") == ["https://192.168.1.20"])
    }

    @Test func addressesCopiedFromTheBrowserLeadToTheServer() {
        #expect(addresses("http://192.168.1.20:8080/admin/people?x=1#top") == ["http://192.168.1.20:8080"])
        #expect(addresses("https://example.com/chek/admin") == ["https://example.com/chek"])
    }

    @Test func localNetworkIsJudgedFromTheWholeHost() {
        for host in ["localhost", "nas", "chek.local", "10.0.0.2", "172.31.255.1", "192.168.0.9", "169.254.1.1", "::1", "[fd12:3456::1]", "fe80::1"] {
            #expect(isLocalNetwork(host), "\(host)")
        }
        for host in ["", "8.8.8.8", "172.32.0.1", "100.101.1.2", "10.0.0.2.example.com", "2001:db8::1", "fdic.gov", "1234"] {
            #expect(!isLocalNetwork(host), "\(host)")
        }
    }

    @Test func eachFailureSaysWhatWouldFixIt() throws {
        let home = try #require(URL(string: "http://192.168.1.20"))
        let timedOut = DisplayError(connectingTo: home, .offline(URLError(.timedOut)))
        #expect(timedOut.message?.contains("192.168.1.20:8080") == true)
        #expect(DisplayError(connectingTo: home, .offline(URLError(.notConnectedToInternet))).kind == .localNetwork)
        #expect(DisplayError(connectingTo: home, .invalidResponse).title == "Not a Chek Library")
        let away = try #require(URL(string: "https://books.example.com"))
        #expect(DisplayError(connectingTo: away, .offline(URLError(.notConnectedToInternet))).title == "Couldn't Connect")
        #expect(DisplayError(connectingTo: away, .offline(URLError(.serverCertificateUntrusted))).message?.contains("certificate") == true)
        #expect(DisplayError(connectingTo: away, .offline(URLError(.secureConnectionFailed))).message?.contains("certificate") == false)
        #expect(DisplayError(connectingTo: away, .offline(URLError(.appTransportSecurityRequiresSecureConnection))).message?.contains("leads to an http:// address") == true)
        #expect(DisplayError(connectingTo: home, .server(status: 401, code: nil)).title == "Not a Chek Library")
    }

    @Test func filesThatFailForOneReasonAreListedUnderIt() {
        let reason = DisplayError(title: "Can't Read", message: "Reads EPUB.")
        let two = ["b.cbr", "a.cbr"].map { ImportFailure(fileName: $0, error: reason) }
        #expect(LibraryStore.summary(of: two) == "Can't Read\nReads EPUB.\n\na.cbr\nb.cbr")
        let mixed = [two[0], ImportFailure(fileName: "x.epub", error: DisplayError(title: "Damaged"))]
        #expect(LibraryStore.summary(of: mixed) == "b.cbr\nCan't Read\nReads EPUB.\n\nx.epub\nDamaged")
    }

    /// An alert keeps the text it opened with, so it waits for every file.
    @Test @MainActor func failuresAreShownOnceEveryImportIsDone() async throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let rar = Data("Rar!".utf8) + Data([0x1A, 7, 0]) + Data(count: 400)
        let files = try ["a.cbr", "b.cbr", "Broken.epub"].map { name in
            let url = folder.appending(path: name)
            try (name == "Broken.epub" ? Data("PK\u{3}\u{4} nope".utf8) : rar).write(to: url)
            return url
        }
        let container = try ModelContainer.chek(inMemory: true)
        let library = LibraryStore(context: container.mainContext)
        library.importBooks(from: files)
        while !library.imports.isEmpty {
            #expect(!library.isShowingFailures)
            try await Task.sleep(for: .milliseconds(5))
        }
        try await wait { library.isShowingFailures }
        #expect(library.shownFailures.count == 3)
        #expect(library.failureSummary.contains("Chek doesn't support this kind of file.\n\na.cbr\nb.cbr"))
        #expect(library.failureSummary.contains("Broken.epub\nThe file may be damaged."))
    }

    /// Waits up to ten seconds for `condition`.
    @MainActor private func wait(until condition: () -> Bool) async throws {
        for _ in 0..<1000 where !condition() {
            try await Task.sleep(for: .milliseconds(10))
        }
        try #require(condition())
    }

    @Test @MainActor func aStalledFileDoesNotHoldBackTheOthers() async throws {
        let (stalled, resume) = AsyncStream.makeStream(of: Void.self)
        let container = try ModelContainer.chek(inMemory: true)
        let library = LibraryStore(context: container.mainContext, patience: .milliseconds(50)) { url in
            if url.lastPathComponent == "Stalled.epub" {
                for await _ in stalled {}
            }
            throw ReaderError.unsupportedFormat(fileName: nil)
        }
        library.importBooks(from: ["Stalled.epub", "a.cbr", "b.cbr"].map { URL(filePath: "/" + $0) })
        try await wait { library.isShowingFailures }
        #expect(library.imports.map(\.fileName) == ["Stalled.epub"])
        #expect(Set(library.shownFailures.map(\.fileName)) == ["a.cbr", "b.cbr"])

        // It fails while the alert is up: the text stays, and it's next.
        resume.finish()
        try await wait { library.imports.isEmpty }
        #expect(library.shownFailures.count == 2)
        library.isShowingFailures = false
        #expect(!library.isShowingFailures)
        try await wait { library.isShowingFailures }
        #expect(library.shownFailures.map(\.fileName) == ["Stalled.epub"])
    }

    @Test func newBooksShowUnderTheRightFilters() {
        #expect(LibraryFilter.all.showsNew(.comic))
        #expect(LibraryFilter.comics.showsNew(.comic))
        #expect(!LibraryFilter.books.showsNew(.comic))
        #expect(!LibraryFilter.finished.showsNew(.book))
    }
}
