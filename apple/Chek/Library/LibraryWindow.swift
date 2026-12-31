import Foundation
import SwiftData

/// How much of the library the Library screen fetches.
///
/// SwiftData runs a screen's query again whenever a book changes, which a
/// page turn does when it saves your place, and fetching 10,000 books takes
/// the main thread about a tenth of a second each time. So the screen
/// starts with the first thousand in the chosen order and fetches twice as
/// many each time you near the end of what it has. Libraries under a
/// thousand books are fetched whole, as before.
nonisolated enum LibraryWindow {
    /// How many books are fetched to begin with.
    static let first = 1_000
    /// Every book, as Select All needs.
    static let everything = Int.max
    /// How far from the end of what's fetched more is asked for, so it
    /// arrives before you reach the end.
    static let lead = 200

    /// The limit to fetch with once the end of `limit` books is near.
    static func next(after limit: Int) -> Int {
        limit > everything / 2 ? everything : limit * 2
    }

    /// Where in `count` fetched books more should be asked for, or nil
    /// when the fetch came up short of `limit`, so there are no more.
    static func triggerIndex(count: Int, limit: Int) -> Int? {
        count > 0 && count >= limit ? max(0, count - lead) : nil
    }

    /// The Library screen's query for these options.
    @MainActor
    static func descriptor(sort: LibrarySort, filter: LibraryFilter, limit: Int) -> FetchDescriptor<Book> {
        var descriptor = FetchDescriptor<Book>(
            predicate: Book.predicate(kind: filter.kind, search: "", finishedOnly: filter == .finished),
            sortBy: sort.descriptors
        )
        descriptor.fetchLimit = limit == everything ? nil : limit
        return descriptor
    }
}
