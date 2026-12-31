import ChekReader
import Foundation
import Testing
@testable import Chek

/// When the reader's controls show.
@MainActor
struct ReaderControlsTests {
    private let session = ReaderSession(
        item: ReadingItem(
            ref: .local(UUID()),
            title: "One",
            kind: .comic,
            content: .source(.file(URL(filePath: "/one.cbz"))),
            startLocation: nil
        ),
        preferences: ReaderPreferences()
    )

    @Test func readingOnPutsThemAwayAndATapBringsThemBack() {
        #expect(session.isShowingControls)
        session.hideControls()
        #expect(!session.isShowingControls)
        session.toggleControls()
        #expect(session.isShowingControls)
    }

    @Test func theyStayForVoiceOverAndSwitchControl() {
        session.keepsControls = true
        session.hideControls()
        #expect(session.isShowingControls)
        session.toggleControls()
        #expect(session.isShowingControls)
    }

    @Test func aTapDoesntCloseAnOpenPanelWhileTheyStay() {
        session.keepsControls = true
        session.show(.contents)
        session.toggleControls()
        #expect(session.panel == .contents)
    }
}
