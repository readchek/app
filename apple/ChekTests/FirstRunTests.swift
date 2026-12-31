import Foundation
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
        #expect(addresses("100.101.1.2:8080").first == "http://100.101.1.2:8080")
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
        for host in ["", "8.8.8.8", "172.32.0.1", "100.128.0.1", "10.0.0.2.example.com", "2001:db8::1", "fdic.gov", "1234"] {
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
        #expect(DisplayError(connectingTo: away, .offline(URLError(.serverCertificateUntrusted))).title == "Couldn't Connect Securely")
    }

    @Test func filesThatFailForOneReasonAreListedUnderIt() {
        let reason = DisplayError(title: "Can't Read", message: "Reads EPUB.")
        let two = ["b.cbr", "a.cbr"].map { ImportFailure(fileName: $0, error: reason) }
        #expect(LibraryStore.summary(of: two) == "Can't Read\nReads EPUB.\n\na.cbr\nb.cbr")
        let mixed = [two[0], ImportFailure(fileName: "x.epub", error: DisplayError(title: "Damaged"))]
        #expect(LibraryStore.summary(of: mixed) == "b.cbr\nCan't Read\nReads EPUB.\n\nx.epub\nDamaged")
    }

    @Test func newBooksShowUnderTheRightFilters() {
        #expect(LibraryFilter.all.showsNew(.comic))
        #expect(LibraryFilter.comics.showsNew(.comic))
        #expect(!LibraryFilter.books.showsNew(.comic))
        #expect(!LibraryFilter.finished.showsNew(.book))
    }
}
