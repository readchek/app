import ChekReader
import Testing
@testable import Chek

/// Which pages the reader reports are places to save: the ones turned to,
/// not the ones that were only laid out.
@MainActor
struct KeptPlaceTests {
    private func page(_ progression: Double, in chapter: Int = 2, position: Int? = nil) -> Locator {
        Locator(
            href: "chapter-\(chapter).xhtml",
            mediaType: "application/xhtml+xml",
            locations: Locator.Locations(progression: progression, position: position)
        )
    }

    private func place(_ kept: inout KeptPlace, _ location: Locator, turned: Locator? = nil, isArriving: Bool = false, isAtEnd: Bool = false, isFinished: Bool = false) -> Locator? {
        kept.place(in: KeptPlace.Report(location: location, turned: turned, isArriving: isArriving), isAtEnd: isAtEnd, isFinished: isFinished)
    }

    @Test func openingAndLayingOutABookKeepItsPlace() {
        var kept = KeptPlace(start: page(0.62))
        #expect(place(&kept, page(0.5)) == nil)
        // The screen turns, then the text gets larger.
        #expect(place(&kept, page(0.6)) == nil)
        #expect(place(&kept, page(0.61)) == nil)
        #expect(place(&kept, page(0.7), turned: page(0.7)) == page(0.7))
        #expect(place(&kept, page(0.65), turned: page(0.7)) == nil)
        #expect(place(&kept, page(0.6), turned: page(0.6)) == page(0.6))
    }

    @Test func aBookWithNoPlaceKeepsItsFirstPage() {
        var kept = KeptPlace(start: nil)
        #expect(place(&kept, page(0, in: 1)) == page(0, in: 1))
        #expect(place(&kept, page(0.2, in: 1), turned: page(0.2, in: 1)) == page(0.2, in: 1))
        #expect(place(&kept, page(0.1, in: 1), turned: page(0.2, in: 1)) == nil)
    }

    @Test func aTurnIsKeptAgainOnceItsPositionIsKnown() {
        var kept = KeptPlace(start: page(0.62))
        #expect(place(&kept, page(0.7), turned: page(0.7)) == page(0.7))
        let known = page(0.7, position: 12)
        #expect(place(&kept, known, turned: known) == known)
    }

    @Test func theLastPageFinishesABookHoweverItWasReached() {
        var kept = KeptPlace(start: page(0.95))
        #expect(place(&kept, page(0.9), isAtEnd: true) == page(0.9))
        #expect(place(&kept, page(0.85), isAtEnd: true, isFinished: true) == nil)
    }

    @Test func goingToAnotherDevicesPlaceKeepsNothingUntilAPageIsTurned() {
        var kept = KeptPlace(start: page(0.62))
        #expect(place(&kept, page(0.5)) == nil)
        let landing = page(0.3, in: 5)
        #expect(place(&kept, landing, turned: landing, isArriving: true) == nil)
        kept.didArrive(turned: landing)
        #expect(place(&kept, landing, turned: landing) == nil)
        // The same page, now with its position.
        let known = page(0.3, in: 5, position: 40)
        #expect(place(&kept, known, turned: known) == nil)
        let next = page(0.4, in: 5)
        #expect(place(&kept, next, turned: next) == next)
        // Turning back to it is a turn.
        #expect(place(&kept, known, turned: known) == known)
    }

    @Test func aPageTurnedOnTheWayToAnotherDevicesPlaceIsKept() {
        var kept = KeptPlace(start: page(0.62))
        #expect(place(&kept, page(0.7), turned: page(0.7), isArriving: true) == nil)
        // The turn took over, so the reader never got there.
        #expect(place(&kept, page(0.7), turned: page(0.7)) == page(0.7))
    }

    @Test func anotherDevicesPlaceOnTheLastPageFinishesTheBook() {
        var kept = KeptPlace(start: page(0.62))
        let landing = page(0.9, in: 5)
        kept.didArrive(turned: landing)
        #expect(place(&kept, landing, turned: landing, isAtEnd: true) == landing)
        #expect(place(&kept, landing, turned: landing, isAtEnd: true, isFinished: true) == nil)
    }
}
