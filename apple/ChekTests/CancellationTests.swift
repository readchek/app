import Foundation
import Testing
@testable import Chek

/// Telling work that was cancelled from work that failed.
struct CancellationTests {
    @Test func swiftCancellationAndCancelledRequestsAreCancellations() {
        #expect(ChekError.isCancellation(CancellationError()))
        #expect(ChekError.isCancellation(ChekError.offline(URLError(.cancelled))))
    }

    @Test func otherFailuresAreNot() {
        #expect(!ChekError.isCancellation(ChekError.offline(URLError(.notConnectedToInternet))))
        #expect(!ChekError.isCancellation(ChekError.unauthorized))
    }
}
