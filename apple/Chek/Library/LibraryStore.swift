import ChekReader
import Foundation
import Observation
import SwiftData

/// Owns every change to the on-device library: importing, removing and
/// marking books. Views read books with `@Query` and come here to change them.
@MainActor
@Observable
final class LibraryStore {
    /// A file being added to the library.
    struct Import: Identifiable, Equatable {
        let id = UUID()
        let fileName: String
    }

    /// Imports that haven't finished, oldest first.
    private(set) var imports: [Import] = []
    /// What became of the files that have finished and haven't been shown yet.
    private(set) var pending = ImportReport()
    /// The result the alert shows. A copy, since an alert keeps the text
    /// it opened with: files that finish while it's up get their own turn.
    private(set) var shownReport = ImportReport()

    /// The failures the alert shows.
    var shownFailures: [ImportFailure] { shownReport.failures }

    /// Whether ``shownReport`` is being shown. Dismissing it clears it.
    var isShowingFailures: Bool {
        get { shownReport.needsShowing }
        set {
            guard !newValue, shownReport.needsShowing else { return }
            shownReport = ImportReport()
            // The alert has to be gone before it can open again.
            showReport(after: .milliseconds(600))
        }
    }

    /// ``shownFailures`` as one message.
    var failureSummary: String { Self.summary(of: shownFailures) }

    /// Every file that couldn't be added, under the reason they share, so a
    /// folder of one unsupported kind doesn't say so once per file.
    static func summary(of failures: [ImportFailure]) -> String {
        var reasons: [DisplayError] = []
        for failure in failures where !reasons.contains(failure.error) {
            reasons.append(failure.error)
        }
        return reasons.map { reason in
            let files = failures.filter { $0.error == reason }.map(\.fileName)
            let why = [reason.title, reason.message].compactMap(\.self)
            return (files.count == 1 ? files + why : why + [""] + files.sorted { $0.localizedStandardCompare($1) == .orderedAscending })
                .joined(separator: "\n")
        }
        .joined(separator: "\n\n")
    }

    /// The kinds of book added since the library last made sure they show.
    private(set) var newKinds: Set<PublicationKind> = []

    /// The library shows every new book, so its filter is yours again.
    func newBooksAreShown() {
        newKinds = []
    }

    private let context: ModelContext
    @ObservationIgnored private var hasCarriedOver = false

    @ObservationIgnored private var showing: Task<Void, Never>?
    private let patience: Duration
    private let fetch: @Sendable (URL) async throws -> StagedFile
    private let persist: (ModelContext) throws -> Void
    /// Opening a book to check it and draw its cover takes memory, so only
    /// a couple are open at once however many files were picked.
    @ObservationIgnored private let reading = Turnstile(2)
    /// Books join the library one at a time, so each is checked against
    /// the ones added before it.
    @ObservationIgnored private let adding = Turnstile(1)

    /// `patience` is how long the result waits for the next import to
    /// finish, so a file stalled in iCloud doesn't hold back the rest.
    /// `fetch` copies a picked file into staging, which is the step that
    /// can stall. `persist` stores the context's changes.
    init(
        context: ModelContext,
        patience: Duration = .seconds(3),
        fetch: @escaping @Sendable (URL) async throws -> StagedFile = { try await BookImporter.stage(from: $0) },
        persist: @escaping (ModelContext) throws -> Void = { try $0.save() }
    ) {
        self.context = context
        self.patience = patience
        self.fetch = fetch
        self.persist = persist
        // An import the app was closed in the middle of left its copy behind.
        LibraryFiles.clearStagingAtLaunch()
    }

    /// Reports a file that couldn't be added. It's shown with any others
    /// once the imports are done, or once none has finished for a while.
    func report(_ failure: ImportFailure) {
        pending.failures.append(failure)
        showReport(after: imports.isEmpty ? .zero : patience)
    }

    private func finish(_ job: Import) {
        imports.removeAll { $0.id == job.id }
        showReport(after: imports.isEmpty ? .zero : patience)
    }

    /// Shows the waiting result after `delay`, counted afresh each time.
    private func showReport(after delay: Duration) {
        showing?.cancel()
        guard pending.needsShowing else {
            // Books that were simply added need no message, and aren't
            // counted in a later one.
            if imports.isEmpty { pending = ImportReport() }
            return
        }
        showing = Task {
            try? await Task.sleep(for: delay)
            guard !Task.isCancelled, !shownReport.needsShowing else { return }
            shownReport = pending
            pending = ImportReport()
        }
    }

    /// Copies each file into the library. A file that can't be read
    /// leaves nothing behind and doesn't stop the rest, and one that's
    /// already a book isn't added twice. The result says what became of each.
    ///
    /// Every file is fetched at once, since that is the step that waits on
    /// wherever it comes from, and one that stalls there must not hold
    /// back the others. See ``store(_:page:make:)`` for the rest.
    func importBooks(from urls: [URL]) {
        for url in urls {
            let job = Import(fileName: url.lastPathComponent)
            imports.append(job)
            Task {
                defer { finish(job) }
                do {
                    let staged = try await fetch(url)
                    switch try await store(staged) {
                    case .added(let imported, _):
                        newKinds.insert(imported.kind)
                        pending.added += 1
                    case .alreadyInLibrary:
                        pending.alreadyInLibrary.append(job.fileName)
                    }
                } catch {
                    report(ImportFailure(fileName: job.fileName, error: DisplayError(importing: error)))
                }
                // "Open in" from another app hands over a copy made for
                // Chek, which nothing else will ever remove.
                if LibraryFiles.isInboxCopy(url) {
                    try? FileManager.default.removeItem(at: url)
                }
            }
        }
    }

    /// How a staged file ended up, when it didn't fail.
    private enum Stored {
        /// It's a book now. `saved` is whether it's safely stored already.
        case added(ImportedBook, saved: Bool)
        /// The book with this id has the same bytes. `place` is what was
        /// read from the file that wasn't added, with where it would start.
        case alreadyInLibrary(UUID, place: ImportedBook)
    }

    /// Makes a book of a staged file. A couple are read at a time, and
    /// they join the library one at a time, each checked against the
    /// books there by then. Neither step waits on anything but the device.
    private func store(_ staged: StagedFile, page: Int? = nil, make: (ImportedBook) -> Book = { Book($0) }) async throws -> Stored {
        await reading.enter()
        let read: StagedBook
        do {
            read = try await BookImporter.read(staged, page: page)
        } catch {
            reading.leave()
            throw error
        }
        reading.leave()

        await adding.enter()
        defer { adding.leave() }
        switch try await BookImporter.add(read, existing: libraryFiles()) {
        case .added(let imported):
            context.insert(make(imported))
            return .added(imported, saved: save())
        case .alreadyInLibrary(let id):
            return .alreadyInLibrary(id, place: read.book)
        }
    }

    /// Every book's file, for telling whether a new file is one of them.
    private func libraryFiles() -> [LibraryFile] {
        let books = (try? context.fetch(FetchDescriptor<Book>())) ?? []
        return books.map { LibraryFile(id: $0.id, url: $0.fileURL, size: $0.fileSize) }
    }

    /// Brings the books someone had in Chibi Manga into the library, each
    /// at the page they left it on. It runs on the first launch after
    /// updating, and again if that was cut short; books that can't be read
    /// are left where they were. `folder` is where Chibi Manga kept them.
    func carryOverChibiMangaLibrary(from folder: URL = ChibiMangaLibrary.folder) async {
        // Each window asks, and only the first should carry anything over.
        guard !hasCarriedOver else { return }
        hasCarriedOver = true
        let entries = ChibiMangaLibrary.pendingEntries(in: folder)
        guard !entries.isEmpty else { return }
        var everyBookIsStored = true
        let jobs = entries.map { Import(fileName: $0.fileName) }
        imports.append(contentsOf: jobs)
        // One at a time, so a large library doesn't open every book at once.
        for (entry, job) in zip(entries, jobs) {
            defer { finish(job) }
            let source = ChibiMangaLibrary.file(for: entry, in: folder)
            let stored: Stored
            do {
                let staged = try await BookImporter.stage(from: source)
                stored = try await store(staged, page: entry.currentPage) { imported in
                    let book = Book(imported, at: entry.lastReadAt ?? .now)
                    // A page kept in Chibi Manga means it was being read, even for
                    // books whose pages don't map to a place here.
                    if entry.currentPage > 0 {
                        book.lastOpenedAt = entry.lastReadAt ?? .now
                    }
                    return book
                }
            } catch {
                // Said once, like a failed import, rather than vanishing.
                report(ImportFailure(fileName: entry.fileName, error: DisplayError(importing: error)))
                // A file that isn't a book never will be. Anything else,
                // such as a full disk, can go better at the next launch.
                if !(error is ReaderError || error is ImportError) {
                    everyBookIsStored = false
                }
                continue
            }
            switch stored {
            case .added(let imported, let saved):
                newKinds.insert(imported.kind)
                // Chibi Manga's file goes only once the book is safely
                // stored. Until then it stays, to be carried over again.
                if saved {
                    try? FileManager.default.removeItem(at: source)
                } else {
                    everyBookIsStored = false
                }
            case .alreadyInLibrary(let id, let place):
                // Carried over before, just as the app was closed, or kept
                // twice in Chibi Manga: the place read furthest is kept.
                if let book = book(id) {
                    keepFurthest(place, of: entry, in: book)
                }
                // The book it matches may not be stored yet either.
                if save() {
                    try? FileManager.default.removeItem(at: source)
                } else {
                    everyBookIsStored = false
                }
            }
        }
        // The list is what the next launch reads to carry over again, so
        // it stays while a book on it isn't stored.
        if everyBookIsStored {
            ChibiMangaLibrary.finish(in: folder)
        }
    }

    /// Moves `book` on to where another copy of it was left, unless it's
    /// already as far.
    private func keepFurthest(_ place: ImportedBook, of entry: ChibiMangaLibrary.Entry, in book: Book) {
        guard entry.currentPage > 0, book.finishedAt == nil else { return }
        if let progress = place.progress, progress > (book.progress ?? 0) {
            book.location = place.location
            book.progress = progress
        }
        if book.lastOpenedAt == nil {
            let opened = entry.lastReadAt ?? .now
            book.lastOpenedAt = opened
            book.recentAt = max(book.recentAt, opened)
        }
    }

    func remove(_ book: Book) {
        remove([book])
    }

    func remove(_ books: [Book]) {
        let ids = books.map(\.id)
        for book in books {
            context.delete(book)
        }
        save()
        for id in ids {
            LibraryFiles.remove(id)
        }
    }

    func markFinished(_ book: Book) {
        markFinished([book])
    }

    func markFinished(_ books: [Book]) {
        for book in books {
            book.finishedAt = .now
            book.progress = 1
        }
        save()
    }

    /// Clears the book's place, so it reads as new.
    func markUnread(_ book: Book) {
        markUnread([book])
    }

    func markUnread(_ books: [Book]) {
        for book in books {
            book.finishedAt = nil
            book.progress = nil
            book.location = nil
            book.lastOpenedAt = nil
        }
        save()
    }

    /// The book with `id`, if it's still in the library.
    func book(_ id: UUID) -> Book? {
        var descriptor = FetchDescriptor<Book>(predicate: #Predicate { $0.id == id })
        descriptor.fetchLimit = 1
        return try? context.fetch(descriptor).first
    }

    /// The books either side of `book` in its series on this device, by
    /// their place in the series, then by title for books without one.
    /// Nil each way at either end, and both ways for a book in no series.
    func neighbors(of book: Book) -> (previous: Book?, next: Book?) {
        guard let series = book.seriesTitle, !series.isEmpty else { return (nil, nil) }
        let wanted: String? = series
        let descriptor = FetchDescriptor<Book>(predicate: #Predicate { $0.seriesTitle == wanted })
        let books = ((try? context.fetch(descriptor)) ?? []).sorted { first, second in
            switch (first.seriesPosition, second.seriesPosition) {
            case let (a?, b?) where a != b: a < b
            case (.some, nil): true
            case (nil, .some): false
            default: first.title.localizedStandardCompare(second.title) == .orderedAscending
            }
        }
        guard let index = books.firstIndex(where: { $0.id == book.id }) else { return (nil, nil) }
        return (
            index > books.startIndex ? books[index - 1] : nil,
            index + 1 < books.endIndex ? books[index + 1] : nil
        )
    }

    /// Whether the changes were stored. A failed save leaves them in the
    /// context, and SwiftData tries again with the next save or its autosave.
    @discardableResult
    private func save() -> Bool {
        (try? persist(context)) != nil
    }
}
