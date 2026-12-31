#if DEBUG
import Foundation
import SwiftData

/// A made-up library for measuring the app with thousands of books.
///
/// `LibraryBenchmarkTests` fills its stores with it. To see the same
/// library on a device, run a debug build with the launch argument
/// `-ChekBenchmarkBooks 10000`: the books are added to the library once,
/// without files or covers, so they list, sort and search but don't open.
/// Delete the app to be rid of them. `docs/big-libraries.md` says what to
/// look at. None of this is in release builds.
enum BenchmarkLibrary {
    /// Adds the books the launch argument asks for, if it's there and
    /// the library doesn't hold that many already.
    static func fillIfAsked(_ container: ModelContainer) {
        let count = UserDefaults.standard.integer(forKey: "ChekBenchmarkBooks")
        guard count > 0, ((try? container.mainContext.fetchCount(FetchDescriptor<Book>())) ?? 0) < count else { return }
        try? fill(container, count: count, hasCovers: false)
    }

    /// The same `count` books every time: half comics in series, a third
    /// started, a tenth finished, added over the last three years.
    static func fill(_ container: ModelContainer, count: Int, hasCovers: Bool = true) throws {
        let context = ModelContext(container)
        context.autosaveEnabled = false
        var random = SeededGenerator(seed: 0x00C4_EC00)
        let adjectives = ["Silent", "Crimson", "Last", "Hidden", "Iron", "Paper", "Midnight", "Golden", "Broken", "Distant", "Hollow", "Wandering"]
        let nouns = ["Dragon", "Garden", "Empire", "Voyage", "Detective", "Kingdom", "Orchard", "Machine", "Witch", "Harbor", "Archive", "Comet"]
        let surnames = ["Tanaka", "Okafor", "Lindqvist", "Moreau", "Sato", "Haddad", "Novak", "Castillo", "Ito", "Brandt", "Mwangi", "Petrov"]
        let now = Date.now
        for index in 0..<count {
            let isComic = index % 2 == 0
            let series = "\(adjectives[index / 40 % adjectives.count]) \(nouns[index / 480 % nouns.count]) \(index / 5760 + 1)"
            let title = isComic
                ? "\(series), Vol. \(index % 40 / 2 + 1)"
                : "The \(adjectives.randomElement(using: &random)!) \(nouns.randomElement(using: &random)!) of \(surnames.randomElement(using: &random)!) \(index)"
            let book = Book(
                ImportedBook(
                    id: UUID(),
                    title: title,
                    authors: "\(surnames[index % surnames.count]) \(surnames[index / surnames.count % surnames.count])",
                    formatName: isComic ? "CBZ" : "EPUB",
                    kind: isComic ? .comic : .book,
                    seriesTitle: isComic ? series : nil,
                    seriesPosition: isComic ? Double(index % 40 / 2 + 1) : nil,
                    fileName: isComic ? "book.cbz" : "book.epub",
                    fileSize: Int64.random(in: 300_000...80_000_000, using: &random),
                    hasCover: hasCovers,
                    location: nil,
                    progress: nil
                ),
                at: now.addingTimeInterval(-Double.random(in: 0...94_608_000, using: &random))
            )
            if index % 3 == 0 {
                let opened = book.addedAt.addingTimeInterval(Double.random(in: 0...86_400, using: &random))
                book.lastOpenedAt = opened
                book.recentAt = opened
                book.progress = Double.random(in: 0.01...0.95, using: &random)
                book.location = Data(#"{"href":"chapter-3.xhtml","type":"application/xhtml+xml","locations":{"progression":0.4,"totalProgression":0.31}}"#.utf8)
                if index % 10 == 0 {
                    book.progress = 1
                    book.finishedAt = opened
                }
            }
            context.insert(book)
        }
        try context.save()
    }
}

/// SplitMix64, so the library is the same on every run and machine.
private struct SeededGenerator: RandomNumberGenerator {
    var state: UInt64

    init(seed: UInt64) {
        state = seed
    }

    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var value = state
        value = (value ^ (value >> 30)) &* 0xBF58_476D_1CE4_E5B9
        value = (value ^ (value >> 27)) &* 0x94D0_49BB_1331_11EB
        return value ^ (value >> 31)
    }
}
#endif
