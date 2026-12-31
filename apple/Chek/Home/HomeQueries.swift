import Foundation
import SwiftData

/// What Home and the Now Reading bar ask the library for.
///
/// These screens stay alive under the reader, and SwiftData runs their
/// queries again each time a page turn saves your place. So each asks for
/// no more than it shows: without a limit, every page turn read thousands
/// of books in a large library to draw twenty covers nobody could see.
/// `LibraryBenchmarkTests` times these same queries.
enum HomeQueries {
    /// How many covers a Home shelf shows.
    static let shelfLength = 20

    /// The books you opened last and haven't finished, latest first.
    /// Continue Reading shows `shelfLength` items from every source, so
    /// it never needs more books than that.
    static var startedBooks: FetchDescriptor<Book> {
        var descriptor = FetchDescriptor(
            predicate: #Predicate<Book> { $0.lastOpenedAt != nil && $0.finishedAt == nil },
            sortBy: [SortDescriptor(\.recentAt, order: .reverse)]
        )
        descriptor.fetchLimit = shelfLength
        return descriptor
    }

    /// The newest books never opened or marked finished, for Recently Added.
    static var newBooks: FetchDescriptor<Book> {
        var descriptor = FetchDescriptor(
            predicate: #Predicate<Book> { $0.lastOpenedAt == nil && $0.finishedAt == nil },
            sortBy: [SortDescriptor(\.addedAt, order: .reverse)]
        )
        descriptor.fetchLimit = shelfLength
        return descriptor
    }

    /// The book you opened last and haven't finished, for the Now Reading bar.
    static var latestBook: FetchDescriptor<Book> {
        var descriptor = FetchDescriptor(
            predicate: #Predicate<Book> { $0.lastOpenedAt != nil && $0.finishedAt == nil },
            sortBy: [SortDescriptor(\.lastOpenedAt, order: .reverse)]
        )
        descriptor.fetchLimit = 1
        return descriptor
    }
}
