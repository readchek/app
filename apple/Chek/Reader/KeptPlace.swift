import ChekReader

/// Decides which of the places the reader reports is a new one to save.
///
/// A location also changes when a page is only laid out: as a book opens,
/// when the screen turns and when the text size changes. That page holds
/// the place it was opened at but starts before it, so saving it would
/// move the place back on every device without a page being read.
struct KeptPlace {
    /// What the reader reports: the page on screen, and the last one turned to.
    struct Report: Equatable {
        var location: Locator?
        var turned: Locator?
    }

    /// Whether the page the publication opens on is a place of its own, as
    /// when it has none yet. Only until a page is turned.
    private var keepsOpeningPage: Bool
    private var lastTurned: Locator?
    /// Whether the reader is being taken to a place that's already kept.
    private var isArriving = false
    /// The page that place landed on, until another is turned to.
    private var landing: Locator?

    init(start: Locator?) {
        keepsOpeningPage = start == nil
    }

    /// Going to a place the server already holds, such as another device's.
    mutating func willArrive() {
        isArriving = true
    }

    /// The reader is there, having last turned to `turned`.
    mutating func didArrive(turned: Locator?) {
        isArriving = false
        lastTurned = turned
        landing = turned
        keepsOpeningPage = false
    }

    /// The place to save for `report`, if it's a new one. The last page
    /// finishes a publication however it was reached.
    mutating func place(in report: Report, isAtEnd: Bool, isFinished: Bool) -> Locator? {
        guard !isArriving, let location = report.location else { return nil }
        let isNew = report.turned != lastTurned
        lastTurned = report.turned
        if isNew, let turned = report.turned {
            keepsOpeningPage = false
            // Reported again once its position is known, which isn't a turn.
            if let landing, turned.isSamePlace(as: landing) { return nil }
            landing = nil
            return turned
        }
        return keepsOpeningPage || (isAtEnd && !isFinished) ? location : nil
    }
}

extension Locator {
    /// Whether two locations show the same page, ignoring details the
    /// reader fills in later, such as the position number.
    func isSamePlace(as other: Locator) -> Bool {
        href == other.href
            && abs((locations.progression ?? 0) - (other.locations.progression ?? 0)) < 0.0001
    }
}
