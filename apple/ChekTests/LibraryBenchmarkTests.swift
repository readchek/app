import ChekReader
import Foundation
import SwiftData
import Testing
@testable import Chek

/// Times what the Library, Search and Home screens ask of the store when
/// the library holds 10,000 books, and prints one `BENCH ios` line each.
///
/// It runs with the other tests, so every CI run carries the numbers for
/// its commit: search the job's log for `BENCH ios`. Each query is the one
/// its screen builds, taken from the same code, so a change there is
/// measured here without touching this file. The store is a real file in a
/// temporary folder, as on a phone, not an in-memory one.
///
/// Scrolling and drawing aren't measured: they need the app on screen.
/// `docs/big-libraries.md` lists what to check by hand.
@MainActor
struct LibraryBenchmarkTests {
    static let bookCount = 10_000

    @Test func tenThousandBooks() throws {
        let folder = URL.temporaryDirectory.appending(path: "chek-bench-\(UUID().uuidString)", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        let schema = Schema(versionedSchema: ChekSchema.self)
        let configuration = ModelConfiguration(schema: schema, url: folder.appending(path: "Chek.store"))
        let container = try ModelContainer(for: schema, migrationPlan: ChekMigrationPlan.self, configurations: configuration)

        let seeded = try measureOnce { try Self.seed(container) }
        report("seed.insert-and-save", seeded.1.milliseconds)

        // Library: each order, then each filter, as LibraryContent asks.
        for sort in LibrarySort.allCases {
            let all = try time("library.fetch.\(sort.rawValue)", container) { context in
                try context.fetch(FetchDescriptor<Book>(predicate: Book.predicate(kind: nil, search: ""), sortBy: sort.descriptors))
            }
            #expect(all == Self.bookCount)
        }
        for filter in [LibraryFilter.books, .comics, .finished] {
            _ = try time("library.fetch.filter-\(filter.rawValue)", container) { context in
                try context.fetch(FetchDescriptor<Book>(
                    predicate: Book.predicate(kind: filter.kind, search: "", finishedOnly: filter == .finished),
                    sortBy: LibrarySort.recent.descriptors
                ))
            }
        }
        // A grid needs every book's id before it draws its first row.
        _ = try timeCount("library.fetch-and-read-ids", container) { context in
            let books = try context.fetch(FetchDescriptor<Book>(sortBy: LibrarySort.recent.descriptors))
            return Set(books.map(\.id)).count
        }

        // Search: the device's own books, as SearchResults asks.
        for (name, text, limit) in [("everywhere", "dragon", 50), ("library-scope", "dragon", 500), ("one-letter", "a", 50), ("no-match", "zzzqqq", 50)] {
            _ = try time("search.\(name)", container) { context -> [Book] in
                var descriptor = FetchDescriptor<Book>(
                    predicate: Book.predicate(kind: nil, search: text),
                    sortBy: [SortDescriptor(\.title, comparator: .localizedStandard)]
                )
                descriptor.fetchLimit = limit
                return try context.fetch(descriptor)
            }
        }

        // Home and the Now Reading bar.
        _ = try time("home.continue-reading", container) { try $0.fetch(HomeQueries.startedBooks) }
        let new = try time("home.recently-added", container) { try $0.fetch(HomeQueries.newBooks) }
        #expect(new > 0)
        _ = try time("now-reading.latest-book", container) { try $0.fetch(HomeQueries.latestBook) }

        // A page turn: ProgressStore finds the book and saves its place.
        let context = ModelContext(container)
        let progress = ProgressStore(context: context)
        let book = try #require(try context.fetch(FetchDescriptor<Book>()).first)
        var page = 0
        let turns = try measure(runs: 30) {
            page += 1
            progress.record(Locator(href: "page-\(page)", mediaType: "image/jpeg"), in: book.ref)
            return 1
        }
        report("reader.page-turn-save", turns.median)

        // What the Library's whole list costs to keep in memory.
        let before = Self.footprint()
        let held = try ModelContext(container).fetch(FetchDescriptor<Book>(sortBy: LibrarySort.title.descriptors))
        let characters = held.reduce(0) { $0 + $1.title.count + $1.authors.count }
        #expect(characters > 0)
        report("memory.library-list-held-mb", Double(Self.footprint() - before) / 1_048_576)
    }

    // MARK: Timing

    private struct Timing {
        var first: Double
        var median: Double
        var count: Int
    }

    /// Runs `body` five times, each on a context of its own so nothing is
    /// left over from the run before, and reports the first and the median.
    private func time<Rows: Collection>(_ name: String, _ container: ModelContainer, _ body: (ModelContext) throws -> Rows) throws -> Int {
        let timing = try measure(runs: 5) { try body(ModelContext(container)).count }
        report(name, timing.median, first: timing.first, rows: timing.count)
        return timing.count
    }

    private func timeCount(_ name: String, _ container: ModelContainer, _ body: (ModelContext) throws -> Int) throws -> Int {
        let timing = try measure(runs: 5) { try body(ModelContext(container)) }
        report(name, timing.median, first: timing.first, rows: timing.count)
        return timing.count
    }

    private func measure(runs: Int, _ body: () throws -> Int) throws -> Timing {
        var times: [Double] = []
        var count = 0
        for _ in 0..<runs {
            let (result, duration) = try measureOnce(body)
            count = result
            times.append(duration.milliseconds)
        }
        return Timing(first: times[0], median: times.sorted()[times.count / 2], count: count)
    }

    private func measureOnce<Result>(_ body: () throws -> Result) throws -> (Result, Duration) {
        let clock = ContinuousClock()
        let start = clock.now
        let result = try body()
        return (result, clock.now - start)
    }

    private func report(_ name: String, _ median: Double, first: Double? = nil, rows: Int? = nil) {
        var line = "BENCH ios \(name) median=\(String(format: "%.2f", median))"
        if let first { line += " first=\(String(format: "%.2f", first))" }
        if let rows { line += " rows=\(rows)" }
        print(line)
    }

    // MARK: The library

    /// The same 10,000 books every run: half comics in series, a third
    /// started, a tenth finished, added over the last three years.
    private static func seed(_ container: ModelContainer) throws {
        let context = ModelContext(container)
        context.autosaveEnabled = false
        var random = SeededGenerator(seed: 0x00C4_EC00)
        let adjectives = ["Silent", "Crimson", "Last", "Hidden", "Iron", "Paper", "Midnight", "Golden", "Broken", "Distant", "Hollow", "Wandering"]
        let nouns = ["Dragon", "Garden", "Empire", "Voyage", "Detective", "Kingdom", "Orchard", "Machine", "Witch", "Harbor", "Archive", "Comet"]
        let surnames = ["Tanaka", "Okafor", "Lindqvist", "Moreau", "Sato", "Haddad", "Novak", "Castillo", "Ito", "Brandt", "Mwangi", "Petrov"]
        let now = Date.now
        for index in 0..<bookCount {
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
                    hasCover: true,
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

    /// The app's memory as iOS counts it against its limit.
    private static func footprint() -> Int64 {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<integer_t>.size)
        let result = withUnsafeMutablePointer(to: &info) { pointer in
            pointer.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        return result == KERN_SUCCESS ? Int64(info.phys_footprint) : 0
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

extension Duration {
    fileprivate var milliseconds: Double {
        Double(components.seconds) * 1000 + Double(components.attoseconds) / 1e15
    }
}
