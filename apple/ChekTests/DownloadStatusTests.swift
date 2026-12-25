import Testing
@testable import Chek

/// Telling a finished download of a publication's file from a refused one.
struct DownloadStatusTests {
    @Test func acceptsAFreshDownloadAndAResumedOne() {
        #expect(Download.isComplete(status: 200))
        #expect(Download.isComplete(status: 206))
    }

    @Test func refusesOtherAnswers() {
        #expect(!Download.isComplete(status: nil))
        #expect(!Download.isComplete(status: 401))
        #expect(!Download.isComplete(status: 404))
        #expect(!Download.isComplete(status: 416))
        #expect(!Download.isComplete(status: 500))
    }
}
