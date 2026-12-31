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
    /// What became of the files added since the result was last shown.
    private(set) var report = ImportReport()

    /// Whether ``report`` is being shown: once the last file is done, and
    /// only when some file wasn't simply added. Dismissing it clears it.
    var isShowingReport: Bool {
        get { imports.isEmpty && report.needsShowing }
        set { if !newValue { report = ImportReport() } }
    }

    private let context: ModelContext
    @ObservationIgnored private var hasCarriedOver = false
    /// Files waiting their turn, with the job that stands for each in ``imports``.
    @ObservationIgnored private var waiting: [(job: Import, url: URL)] = []
    /// The task adding the waiting files one after another, while there are any.
    @ObservationIgnored private var importing: Task<Void, Never>?

    init(context: ModelContext) {
        self.context = context
        // An import the app was closed in the middle of left its copy behind.
        LibraryFiles.clearStaging()
    }

    /// Copies each file into the library, one after another, so each sees
    /// the books added before it. A file that can't be read leaves nothing
    /// behind and doesn't stop the rest, and one that's already a book
    /// isn't added twice. ``report`` says what became of each.
    func importBooks(from urls: [URL]) {
        let jobs = urls.map { (job: Import(fileName: $0.lastPathComponent), url: $0) }
        imports.append(contentsOf: jobs.map(\.job))
        waiting.append(contentsOf: jobs)
        guard importing == nil else { return }
        importing = Task {
            while !waiting.isEmpty {
                let next = waiting.removeFirst()
                await add(next.url, named: next.job.fileName)
                imports.removeAll { $0.id == next.job.id }
            }
            importing = nil
        }
    }

    private func add(_ url: URL, named fileName: String) async {
        do {
            switch try await BookImporter.importBook(from: url, existing: libraryFiles()) {
            case .added(let imported):
                context.insert(Book(imported))
                save()
                report.added += 1
            case .alreadyInLibrary:
                report.alreadyInLibrary.append(fileName)
            }
        } catch {
            report.failures.append(Self.failure(fileName: fileName, error: error))
        }
        // "Open in" from another app hands over a copy made for Chek,
        // which nothing else will ever remove.
        if LibraryFiles.isInboxCopy(url) {
            try? FileManager.default.removeItem(at: url)
        }
    }

    /// Every book's file, for telling whether a new file is one of them.
    private func libraryFiles() -> [LibraryFile] {
        let books = (try? context.fetch(FetchDescriptor<Book>())) ?? []
        return books.map { LibraryFile(id: $0.id, url: $0.fileURL, size: $0.fileSize) }
    }

    /// Why a file couldn't be added, in words for people. The reader's own
    /// messages are written for developers.
    static func failure(fileName: String, error: any Error) -> ImportFailure {
        let shown = if let error = error as? ReaderError {
            DisplayError(reader: error, kind: .book)
        } else {
            DisplayError(error)
        }
        return ImportFailure(fileName: fileName, title: shown.title, message: shown.message)
    }

    /// Brings the books someone had in Chibi Manga into the library, each
    /// at the page they left it on. It runs on the first launch after
    /// updating, and again if that was cut short; books that can't be read
    /// are left where they were.
    func carryOverChibiMangaLibrary() async {
        // Each window asks, and only the first should carry anything over.
        guard !hasCarriedOver else { return }
        hasCarriedOver = true
        let entries = ChibiMangaLibrary.pendingEntries()
        guard !entries.isEmpty else { return }
        let jobs = entries.map { Import(fileName: $0.fileName) }
        imports.append(contentsOf: jobs)
        // One at a time, so a large library doesn't open every book at once.
        for (entry, job) in zip(entries, jobs) {
            defer { imports.removeAll { $0.id == job.id } }
            let source = ChibiMangaLibrary.file(for: entry)
            let outcome: ImportOutcome
            do {
                outcome = try await BookImporter.importBook(from: source, page: entry.currentPage, existing: libraryFiles())
            } catch {
                // Said once, like a failed import, rather than vanishing.
                report.failures.append(Self.failure(fileName: entry.fileName, error: error))
                continue
            }
            switch outcome {
            case .added(let imported):
                let book = Book(imported, at: entry.lastReadAt ?? .now)
                // A page kept in Chibi Manga means it was being read, even for
                // books whose pages don't map to a place here.
                if entry.currentPage > 0 {
                    book.lastOpenedAt = entry.lastReadAt ?? .now
                }
                context.insert(book)
                // Chibi Manga's file goes only once the book is safely
                // stored. Until then it stays, to be carried over again.
                if save() {
                    try? FileManager.default.removeItem(at: source)
                }
            case .alreadyInLibrary:
                // Carried over before, just as the app was closed.
                try? FileManager.default.removeItem(at: source)
            }
        }
        ChibiMangaLibrary.finish()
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
        (try? context.save()) != nil
    }
}
