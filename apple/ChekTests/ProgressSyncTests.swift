import ChekReader
import Foundation
import Testing
@testable import Chek

/// What the app does when its place in a server publication and the
/// server's differ: when opening it, and when the server refuses a save.
@MainActor
struct ProgressSyncTests {
    private func page(_ number: Int, of count: Int = 200) -> Locator {
        Locator(
            href: "pages/\(number)",
            mediaType: "image/jpeg",
            locations: Locator.Locations(progression: 0, totalProgression: Double(number - 1) / Double(count), position: number)
        )
    }

    private func server(_ revision: Int64, at locator: Locator?, device: String? = "iPad") -> ChekAPI.Progress {
        ChekAPI.Progress(revision: revision, locator: locator, device: device, updatedAt: nil)
    }

    // MARK: - A refused save

    @Test func aConflictWithAnotherDeviceAsks() {
        let answer = ServerSync.answer(toConflict: server(4, at: page(90)), sent: page(12))
        #expect(answer == .ask(OtherDevicePosition(locator: page(90), device: "iPad", updatedAt: nil, revision: 4)))
    }

    /// An upload that arrived but whose answer was lost is sent again on
    /// the old revision, and conflicts with itself.
    @Test func aConflictWithTheSamePlaceOnlyCatchesUp() {
        #expect(ServerSync.answer(toConflict: server(4, at: page(12)), sent: page(12)) == .catchUp)
    }

    /// A server restored from a backup, or one whose database was replaced,
    /// has no place. The device's must still go up, not be marked as sent.
    @Test func aConflictWithNoPlaceSendsThisOneAgain() {
        #expect(ServerSync.answer(toConflict: server(0, at: nil, device: nil), sent: page(12)) == .sendAgain)
    }

    /// Page 12 was sent and arrived, but its answer was lost; the reader
    /// went on to page 30, whose save names the old revision. The place in
    /// the way is this device's own, so nothing is asked.
    @Test func aConflictWithThisDevicesOwnUnansweredSaveSendsAgain() {
        #expect(ServerSync.answer(toConflict: server(4, at: page(12)), sent: page(30), unanswered: page(12)) == .sendAgain)
    }

    /// Another device saved since the unanswered one, so it's theirs.
    @Test func aConflictWithAnotherPlaceStillAsksAfterAnUnansweredSave() {
        let answer = ServerSync.answer(toConflict: server(5, at: page(90)), sent: page(30), unanswered: page(12))
        #expect(answer == .ask(OtherDevicePosition(locator: page(90), device: "iPad", updatedAt: nil, revision: 5)))
    }

    // MARK: - Opening

    @Test func openingWithNothingNewerDoesNothing() {
        #expect(ServerSync.answer(toServer: server(3, at: page(90)), local: page(12), localRevision: 3) == .nothing)
        #expect(ServerSync.answer(toServer: server(0, at: nil), local: nil, localRevision: 0) == .nothing)
    }

    @Test func openingForTheFirstTimeHereStartsWhereAnotherDeviceLeftOff() {
        #expect(ServerSync.answer(toServer: server(3, at: page(90)), local: nil, localRevision: 0) == .adopt)
    }

    @Test func openingAtTheSamePlaceAsAnotherDeviceOnlyCatchesUp() {
        #expect(ServerSync.answer(toServer: server(5, at: page(12)), local: page(12), localRevision: 3) == .catchUp)
    }

    @Test func openingWhenAnotherDeviceIsElsewhereAsks() {
        let answer = ServerSync.answer(toServer: server(5, at: page(90)), local: page(12), localRevision: 3)
        #expect(answer == .ask(OtherDevicePosition(locator: page(90), device: "iPad", updatedAt: nil, revision: 5)))
    }

    /// The place was uploaded once (revision 3) and the server has since
    /// lost it. Nothing is waiting to upload, so without this the server
    /// would never get it back.
    @Test func openingWhenTheServerLostItsCopySendsThisDevicesPlace() {
        #expect(ServerSync.answer(toServer: server(0, at: nil, device: nil), local: page(12), localRevision: 3) == .sendMine)
    }

    /// Marking it as unread took the place away and counted the revision up.
    @Test func openingWhatWasMarkedUnreadElsewhereStartsOver() {
        #expect(ServerSync.answer(toServer: server(4, at: nil), local: page(12), localRevision: 3) == .startOver)
        // Read here since, offline: that place is newer.
        #expect(ServerSync.answer(toServer: server(4, at: nil), local: page(12), localRevision: 3, unsent: true) == .sendMine)
    }

    /// A place read offline and never uploaded goes up the usual way.
    @Test func openingWithAPlaceNeverUploadedLeavesItToTheUsualUpload() {
        #expect(ServerSync.answer(toServer: server(0, at: nil, device: nil), local: page(12), localRevision: 0) == .nothing)
    }
}
