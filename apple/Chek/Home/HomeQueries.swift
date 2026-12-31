import Foundation
import SwiftData

/// What Home and the Now Reading bar ask the library for, kept in one
/// place so `LibraryBenchmarkTests` times the same queries the screens run.
enum HomeQueries {
    /// Books you've opened and not finished, latest first.
    static var startedBooks: FetchDescriptor<Book> {
        FetchDescriptor(
            predicate: #Predicate<Book> { $0.lastOpenedAt != nil && $0.finishedAt == nil },
            sortBy: [SortDescriptor(\.recentAt, order: .reverse)]
        )
    }

    /// Books never opened, newest first, for Recently Added.
    static var newBooks: FetchDescriptor<Book> {
        FetchDescriptor(
            predicate: #Predicate<Book> { $0.lastOpenedAt == nil },
            sortBy: [SortDescriptor(\.addedAt, order: .reverse)]
        )
    }

    /// The book you opened last and haven't finished, for the Now Reading bar.
    static var latestBook: FetchDescriptor<Book> {
        FetchDescriptor(
            predicate: #Predicate<Book> { $0.lastOpenedAt != nil && $0.finishedAt == nil },
            sortBy: [SortDescriptor(\.lastOpenedAt, order: .reverse)]
        )
    }
}
