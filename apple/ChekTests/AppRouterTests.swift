import Foundation
import Testing
@testable import Chek

@MainActor
struct AppRouterTests {
    /// A removed library's screens leave every tab, and other libraries'
    /// screens stay.
    @Test func removingALibraryClosesItsScreens() {
        let gone = UUID()
        let kept = UUID()
        let router = AppRouter()
        let comics = ChekAPI.Library(id: 1, name: "Comics")
        router.homePath = [.updates, .sourceSeries(gone, source: "x", seriesID: "s", title: "S")]
        router.browsePath = [.server(gone), .serverLibrary(gone, comics), .series(gone, seriesID: 2, title: "S", count: 1)]
        router.searchPath = [.server(kept), .extensions(gone)]
        router.tab = .server(gone)

        router.serverRemoved(gone)

        #expect(router.homePath == [.updates])
        #expect(router.browsePath.isEmpty)
        #expect(router.searchPath == [.server(kept)])
        #expect(router.tab == .browse)
    }
}
