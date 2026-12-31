import ChekReader
import Foundation
import SwiftData
import SwiftUI
import Testing
import UIKit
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
@Suite(.serialized)
struct LibraryBenchmarkTests {
    static let bookCount = 10_000
    /// This run's stores, which the other test may still be using.
    private static var folders: Set<String> = []

    /// A store on disk holding the 10,000 books, and the folder to delete after.
    private func library() throws -> ModelContainer {
        // Stores from earlier runs go now rather than when their test
        // ends: a window can still hold a container open then, and
        // deleting the file under it fills the log with errors.
        let temporary = URL.temporaryDirectory
        for name in (try? FileManager.default.contentsOfDirectory(atPath: temporary.path(percentEncoded: false))) ?? [] where name.hasPrefix("chek-bench-") && !Self.folders.contains(name) {
            try? FileManager.default.removeItem(at: temporary.appending(path: name))
        }
        let name = "chek-bench-\(UUID().uuidString)"
        Self.folders.insert(name)
        let folder = temporary.appending(path: name, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let schema = Schema(versionedSchema: ChekSchema.self)
        let configuration = ModelConfiguration(schema: schema, url: folder.appending(path: "Chek.store"))
        let container = try ModelContainer(for: schema, migrationPlan: ChekMigrationPlan.self, configurations: configuration)
        try Self.seed(container)
        return container
    }

    /// The screens behind the reader stay alive while you read, and each
    /// holds a query. This turns pages with one such screen in a window
    /// and times how long the main thread is busy bringing it up to date.
    @Test func pageTurnsWithAScreenBehindTheReader() throws {
        let container = try library()
        let progress = ProgressStore(context: container.mainContext)
        let book = try #require(try container.mainContext.fetch(HomeQueries.startedBooks).first)
        let screens: [(String, FetchDescriptor<Book>)] = [
            ("library", LibraryWindow.descriptor(sort: .recent, filter: .all, limit: LibraryWindow.first)),
            ("home.continue-reading", HomeQueries.startedBooks),
            ("home.recently-added", HomeQueries.newBooks),
            ("now-reading-bar", HomeQueries.latestBook),
        ]
        var page = 0
        for (name, descriptor) in screens {
            let counter = BodyCounter()
            let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
            window.rootViewController = UIHostingController(rootView: QueryProbe(descriptor, counter: counter).modelContainer(container))
            window.isHidden = false
            window.layoutIfNeeded()
            spin(until: { counter.bodies > 0 })
            #expect(counter.bodies > 0)
            var times: [Double] = []
            for _ in 0..<7 {
                page += 1
                let seen = counter.bodies
                let clock = ContinuousClock()
                let start = clock.now
                progress.record(Locator(href: "page-\(page)", mediaType: "image/jpeg"), in: book.ref)
                spin(until: { counter.bodies > seen })
                times.append((clock.now - start).milliseconds)
                // Whether the screen was brought up to date at all decides
                // if the time means anything, so it's said in the line.
                if counter.bodies == seen { times[times.count - 1] = -1 }
            }
            window.isHidden = true
            window.rootViewController = nil
            let updated = times.filter { $0 >= 0 }
            report("page-turn.updates-\(name)", updated.isEmpty ? -1 : updated.sorted()[updated.count / 2], rows: counter.rows)
        }
    }

    /// The same, in the app's own arrangement: Home's three queries on the
    /// selected tab, the Library on a tab visited earlier, and the reader
    /// covering both. It says which screens are brought up to date on a
    /// page turn while they can't be seen, and how long the main thread
    /// takes over it.
    @Test(arguments: [0, 1]) func pageTurnsUnderTheReader(from tab: Int) throws {
        let name = tab == 0 ? "from-home" : "from-library"
        let container = try library()
        let progress = ProgressStore(context: container.mainContext)
        let book = try #require(try container.mainContext.fetch(HomeQueries.startedBooks).first)
        let stage = StageModel()
        let window = Self.window()
        window.rootViewController = UIHostingController(rootView: Stage(model: stage).modelContainer(container))
        window.makeKeyAndVisible()
        defer {
            window.isHidden = true
            window.rootViewController = nil
        }
        spin(until: { stage.home.bodies > 0 })
        stage.tab = 1
        spin(until: { stage.library.bodies > 0 })
        stage.tab = tab
        settle()
        stage.isReading = true
        spin(until: { stage.isReaderShown })
        settle()
        // Without the reader up and the Library visited, the numbers below mean something else.
        #expect(stage.isReaderShown && stage.library.bodies > 0)

        var times: [Double] = []
        let before = (stage.home.bodies, stage.library.bodies)
        for page in 1...7 {
            let clock = ContinuousClock()
            let start = clock.now
            var last = start
            var seen = stage.home.bodies + stage.library.bodies
            progress.record(Locator(href: "under-\(page)", mediaType: "image/jpeg"), in: book.ref)
            // Until nothing has been brought up to date for 50 ms.
            while clock.now - last < .milliseconds(50), clock.now - start < .seconds(2) {
                RunLoop.main.run(mode: .default, before: Date.now.addingTimeInterval(0.001))
                let now = stage.home.bodies + stage.library.bodies
                if now != seen {
                    seen = now
                    last = clock.now
                }
            }
            times.append((last - start).milliseconds)
        }
        report("under-reader.\(name).page-turn-main-thread", times.sorted()[times.count / 2])
        report("under-reader.\(name).home-updates-in-7-turns", Double(stage.home.bodies - before.0), rows: stage.home.rows)
        report("under-reader.\(name).library-updates-in-7-turns", Double(stage.library.bodies - before.1), rows: stage.library.rows)
    }

    /// The real Library screen over the 10,000 books, scrolled down a
    /// screen at a time: it fetches more as the end of what it has nears,
    /// never jumps back, and each step's time on the main thread is kept.
    @Test func theLibraryFetchesMoreAsYouScroll() throws {
        let container = try library()
        let defaults = try #require(UserDefaults(suiteName: "chek-bench-\(UUID().uuidString)"))
        let app = AppDependencies(container: container, defaults: defaults)
        let window = Self.window()
        window.rootViewController = UIHostingController(rootView: LibraryView().appEnvironment(app).modelContainer(container))
        window.makeKeyAndVisible()
        defer {
            window.isHidden = true
            window.rootViewController = nil
        }
        settle()
        let scroll = try #require(Self.scrollView(in: window))
        let screen = scroll.bounds.height
        let first = scroll.contentSize.height
        #expect(first > screen * 20)

        var steps: [Double] = []
        /// The steps on which more books arrived.
        var growthSteps: [Double] = []
        var jumpsBack = 0
        var growths = 0
        var height = first
        // Far enough to pass the end of the first thousand twice.
        while steps.count < 1_500, growths < 2 {
            let target = min(scroll.contentOffset.y + screen * 0.9, scroll.contentSize.height - screen)
            let clock = ContinuousClock()
            let start = clock.now
            scroll.setContentOffset(CGPoint(x: 0, y: target), animated: false)
            scroll.layoutIfNeeded()
            for _ in 0..<3 {
                RunLoop.main.run(mode: .default, before: Date.now.addingTimeInterval(0.001))
            }
            steps.append((clock.now - start).milliseconds)
            if scroll.contentOffset.y < target - 1 { jumpsBack += 1 }
            if scroll.contentSize.height > height * 1.5 {
                growthSteps.append(steps[steps.count - 1])
                growths += 1
                height = scroll.contentSize.height
            }
        }
        #expect(growths == 2)
        #expect(jumpsBack == 0)
        // Twice the books, then twice again, is about four times the height.
        #expect(scroll.contentSize.height > first * 3.5)
        let sorted = steps.sorted()
        report("library.scroll-step", sorted[sorted.count / 2], first: sorted[sorted.count - 1], rows: steps.count)
        report("library.scroll-step.first", steps[0])
        report("library.scroll-step.second-worst", sorted[sorted.count - 2])
        report("library.scroll-step.fetching-second-thousand", growthSteps[0])
        report("library.scroll-step.fetching-next-two-thousand", growthSteps[1])
        report("library.scroll.height-over-first", scroll.contentSize.height / first)
    }

    /// How long the Library screen takes to appear, with the first
    /// thousand books as it now fetches, and with all of them as before.
    @Test(arguments: [LibraryWindow.first, LibraryWindow.everything]) func theLibraryAppears(fetching limit: Int) throws {
        let container = try library()
        let defaults = try #require(UserDefaults(suiteName: "chek-bench-\(UUID().uuidString)"))
        let app = AppDependencies(container: container, defaults: defaults)
        let window = Self.window()
        defer {
            window.isHidden = true
            window.rootViewController = nil
        }
        let clock = ContinuousClock()
        let start = clock.now
        window.rootViewController = UIHostingController(rootView: LibraryView(limit: limit).appEnvironment(app).modelContainer(container))
        window.makeKeyAndVisible()
        window.layoutIfNeeded()
        var scroll: UIScrollView?
        spin(until: {
            scroll = Self.scrollView(in: window)
            return (scroll?.contentSize.height ?? 0) > 2_000
        })
        report("library.screen-appears.\(limit == LibraryWindow.everything ? "everything" : "first-thousand")", (clock.now - start).milliseconds)
        #expect(scroll != nil)
    }

    @Test func theWindowGrowsOnlyWhileThereMayBeMore() {
        #expect(LibraryWindow.triggerIndex(count: 0, limit: 1_000) == nil)
        #expect(LibraryWindow.triggerIndex(count: 999, limit: 1_000) == nil)
        #expect(LibraryWindow.triggerIndex(count: 1_000, limit: 1_000) == 800)
        #expect(LibraryWindow.triggerIndex(count: 50, limit: 50) == 0)
        #expect(LibraryWindow.triggerIndex(count: 10_000, limit: LibraryWindow.everything) == nil)
        #expect(LibraryWindow.next(after: 1_000) == 2_000)
        #expect(LibraryWindow.next(after: LibraryWindow.everything) == LibraryWindow.everything)
        #expect(LibraryWindow.next(after: LibraryWindow.everything / 2 + 1) == LibraryWindow.everything)
    }

    private static func window() -> UIWindow {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        return scene.map(UIWindow.init(windowScene:)) ?? UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
    }

    /// The tallest scroll view under `view`, which is the grid's.
    private static func scrollView(in view: UIView) -> UIScrollView? {
        var found: UIScrollView?
        var waiting = [view]
        while let next = waiting.popLast() {
            if let scroll = next as? UIScrollView, scroll.contentSize.height > (found?.contentSize.height ?? 0) {
                found = scroll
            }
            waiting.append(contentsOf: next.subviews)
        }
        return found
    }

    /// Lets animations and anything queued finish.
    private func settle() {
        let deadline = Date.now.addingTimeInterval(0.8)
        while Date.now < deadline {
            RunLoop.main.run(mode: .default, before: Date.now.addingTimeInterval(0.01))
        }
    }

    /// Lets the main run loop work until `done`, for half a second at most.
    private func spin(until done: () -> Bool) {
        let deadline = Date.now.addingTimeInterval(3)
        while !done(), Date.now < deadline {
            RunLoop.main.run(mode: .default, before: Date.now.addingTimeInterval(0.001))
        }
    }

    @Test func tenThousandBooks() throws {
        let container = try library()

        // Library: each order, then each filter, as LibraryContent asks.
        // `open` is what the screen fetches when it appears and again on
        // each change to a book; `everything` is the whole library, which
        // Select All fetches and scrolling to the end works up to.
        for sort in LibrarySort.allCases {
            _ = try time("library.open.\(sort.rawValue)", container) { context in
                try context.fetch(LibraryWindow.descriptor(sort: sort, filter: .all, limit: LibraryWindow.first))
            }
            let all = try time("library.everything.\(sort.rawValue)", container) { context in
                try context.fetch(LibraryWindow.descriptor(sort: sort, filter: .all, limit: LibraryWindow.everything))
            }
            #expect(all == Self.bookCount)
        }
        for filter in [LibraryFilter.books, .comics, .finished] {
            _ = try time("library.open.filter-\(filter.rawValue)", container) { context in
                try context.fetch(LibraryWindow.descriptor(sort: .recent, filter: filter, limit: LibraryWindow.first))
            }
        }
        // A grid needs the id of every book it's given before it draws its first row.
        _ = try timeCount("library.open-and-read-ids", container) { context in
            let books = try context.fetch(LibraryWindow.descriptor(sort: .recent, filter: .all, limit: LibraryWindow.first))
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
        if let first { line += " first-or-worst=\(String(format: "%.2f", first))" }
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
}

/// Counts how often a probe's body ran and how many books it last saw.
@MainActor
private final class BodyCounter {
    var bodies = 0
    var rows = 0
}

/// A view that keeps one query alive, as a screen does.
private struct QueryProbe: View {
    @Query private var books: [Book]
    let counter: BodyCounter

    init(_ descriptor: FetchDescriptor<Book>, counter: BodyCounter) {
        _books = Query(descriptor)
        self.counter = counter
    }

    var body: some View {
        counter.bodies += 1
        counter.rows = books.count
        return Text(verbatim: "\(books.count)")
    }
}

/// What the stage shows, and what its screens have done.
@MainActor
@Observable
private final class StageModel {
    var tab = 0
    var isReading = false
    @ObservationIgnored var isReaderShown = false
    @ObservationIgnored let home = BodyCounter()
    @ObservationIgnored let library = BodyCounter()
}

/// The app's shape in small: two tabs and a reader over them.
private struct Stage: View {
    @Bindable var model: StageModel

    var body: some View {
        TabView(selection: $model.tab) {
            Tab("Home", systemImage: "house", value: 0) {
                VStack {
                    QueryProbe(HomeQueries.startedBooks, counter: model.home)
                    QueryProbe(HomeQueries.newBooks, counter: model.home)
                    QueryProbe(HomeQueries.latestBook, counter: model.home)
                }
            }
            Tab("Library", systemImage: "books.vertical", value: 1) {
                QueryProbe(LibraryWindow.descriptor(sort: .recent, filter: .all, limit: LibraryWindow.first), counter: model.library)
            }
        }
        .fullScreenCover(isPresented: $model.isReading) {
            Text(verbatim: "Reader")
                .onAppear { model.isReaderShown = true }
        }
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
