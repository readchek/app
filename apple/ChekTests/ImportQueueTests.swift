import ChekReader
import Foundation
import SwiftData
import Testing
@testable import Chek

/// Many files picked at once: fetched together, added one at a time.
@MainActor
struct ImportQueueTests {
    /// Files to pick, removed when the test ends along with any book they became.
    private final class Picked {
        let folder = FileManager.default.temporaryDirectory.appending(path: "ChekTests-\(UUID().uuidString)", directoryHint: .isDirectory)

        init() {
            try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        }

        deinit {
            try? FileManager.default.removeItem(at: folder)
        }

        func file(_ name: String, _ text: String) -> URL {
            let url = folder.appending(path: name)
            try? Data(text.utf8).write(to: url)
            return url
        }
    }

    /// Waits up to ten seconds for `condition`.
    private func wait(until condition: () -> Bool) async throws {
        for _ in 0..<1000 where !condition() {
            try await Task.sleep(for: .milliseconds(10))
        }
        try #require(condition())
    }

    private func books(in container: ModelContainer) throws -> [Book] {
        try container.mainContext.fetch(FetchDescriptor<Book>())
    }

    private func removeFiles(of books: [Book]) {
        for book in books {
            LibraryFiles.remove(book.id)
        }
    }

    @Test func twoCopiesPickedTogetherMakeOneBook() async throws {
        let picked = Picked()
        // Words no other test's book has, since they share the library's folder.
        let words = "The same words, \(UUID().uuidString)"
        let container = try ModelContainer.chek(inMemory: true)
        let library = LibraryStore(context: container.mainContext)
        library.importBooks(from: [
            picked.file("Emma.txt", words),
            picked.file("Emma copy.txt", words),
            picked.file("Emma again.txt", words),
            picked.file("Persuasion.txt", "Other words, \(UUID().uuidString)"),
        ])
        try await wait { library.imports.isEmpty }
        let added = try books(in: container)
        defer { removeFiles(of: added) }
        #expect(added.count == 2)
        try await wait { library.isShowingFailures }
        #expect(library.shownFailures.isEmpty)
        #expect(library.shownReport.added == 2)
        #expect(library.shownReport.alreadyInLibrary.count == 2)
        #expect(library.shownReport.title == "Already in Your Library")
    }

    @Test func aStalledFileDoesNotHoldBackTheBooksBehindIt() async throws {
        let picked = Picked()
        let (stalled, resume) = AsyncStream.makeStream(of: Void.self)
        let container = try ModelContainer.chek(inMemory: true)
        let library = LibraryStore(context: container.mainContext, patience: .milliseconds(50)) { url in
            if url.lastPathComponent == "Stalled.txt" {
                for await _ in stalled {}
            }
            return try await BookImporter.stage(from: url)
        }
        library.importBooks(from: [
            picked.file("Stalled.txt", "Stalled, \(UUID().uuidString)"),
            picked.file("One.txt", "One, \(UUID().uuidString)"),
            picked.file("Two.txt", "Two, \(UUID().uuidString)"),
            picked.file("Empty.txt", ""),
        ])
        // The books behind the stalled file are added, and the one that
        // failed is said, while it's still waiting.
        try await wait { (try? books(in: container).count) == 2 && library.isShowingFailures }
        #expect(library.imports.map(\.fileName) == ["Stalled.txt"])
        #expect(library.shownFailures.map(\.fileName) == ["Empty.txt"])

        resume.finish()
        try await wait { library.imports.isEmpty }
        let added = try books(in: container)
        defer { removeFiles(of: added) }
        #expect(added.count == 3)
    }

    @Test func booksThatAreSimplyAddedSayNothing() async throws {
        let picked = Picked()
        let container = try ModelContainer.chek(inMemory: true)
        let library = LibraryStore(context: container.mainContext, patience: .milliseconds(50))
        library.importBooks(from: [picked.file("Quiet.txt", "Quiet, \(UUID().uuidString)")])
        try await wait { library.imports.isEmpty }
        let added = try books(in: container)
        defer { removeFiles(of: added) }
        try await Task.sleep(for: .milliseconds(200))
        #expect(added.count == 1)
        #expect(!library.isShowingFailures)
        // And they aren't counted in a later result.
        #expect(library.pending == ImportReport())
    }

    /// A Chibi Manga library of one book, in a folder of the test's own.
    private func chibiMangaLibrary(in picked: Picked) throws -> (folder: URL, book: URL) {
        let folder = picked.folder.appending(path: "imports", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let book = folder.appending(path: "Old favourite.txt")
        try Data("An old favourite, \(UUID().uuidString)".utf8).write(to: book)
        try Data(#"[{"fileName": "Old favourite.txt", "currentPage": 0}]"#.utf8).write(to: folder.appending(path: ".library.json"))
        return (folder, book)
    }

    @Test func aBookCarriedOverButNotStoredIsCarriedOverAgain() async throws {
        struct StoreIsFull: Error {}
        let picked = Picked()
        let chibi = try chibiMangaLibrary(in: picked)
        let container = try ModelContainer.chek(inMemory: true)
        let failing = LibraryStore(context: container.mainContext, persist: { _ in throw StoreIsFull() })
        await failing.carryOverChibiMangaLibrary(from: chibi.folder)
        defer { removeFiles(of: (try? books(in: container)) ?? []) }
        // Chibi Manga's file and list are still there for the next launch.
        #expect(try books(in: container).count == 1)
        #expect(FileManager.default.fileExists(atPath: chibi.book.path))
        #expect(ChibiMangaLibrary.pendingEntries(in: chibi.folder).count == 1)

        // The next launch finds the book already here, and finishes.
        let next = LibraryStore(context: container.mainContext)
        await next.carryOverChibiMangaLibrary(from: chibi.folder)
        #expect(try books(in: container).count == 1)
        #expect(!FileManager.default.fileExists(atPath: chibi.book.path))
        #expect(ChibiMangaLibrary.pendingEntries(in: chibi.folder).isEmpty)
        #expect(!next.isShowingFailures)
    }

    @Test func carryingOverTwiceAddsEachBookOnce() async throws {
        let picked = Picked()
        let chibi = try chibiMangaLibrary(in: picked)
        let container = try ModelContainer.chek(inMemory: true)
        let library = LibraryStore(context: container.mainContext)
        await library.carryOverChibiMangaLibrary(from: chibi.folder)
        defer { removeFiles(of: (try? books(in: container)) ?? []) }
        #expect(try books(in: container).count == 1)
        #expect(!FileManager.default.fileExists(atPath: chibi.book.path))
        #expect(ChibiMangaLibrary.pendingEntries(in: chibi.folder).isEmpty)

        // A second window, and then a second launch.
        await library.carryOverChibiMangaLibrary(from: chibi.folder)
        await LibraryStore(context: container.mainContext).carryOverChibiMangaLibrary(from: chibi.folder)
        #expect(try books(in: container).count == 1)
        #expect(!library.isShowingFailures)
    }

    @Test func aBookKeptTwiceKeepsThePlaceReadFurthest() async throws {
        let picked = Picked()
        let folder = picked.folder.appending(path: "imports", directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let words = Data("Kept twice, \(UUID().uuidString)".utf8)
        for name in ["Twice.txt", "Twice copy.txt"] {
            try words.write(to: folder.appending(path: name))
        }
        let list = #"[{"fileName": "Twice.txt", "currentPage": 0}, {"fileName": "Twice copy.txt", "currentPage": 12, "lastReadAt": 1000}]"#
        try Data(list.utf8).write(to: folder.appending(path: ".library.json"))
        let container = try ModelContainer.chek(inMemory: true)
        await LibraryStore(context: container.mainContext).carryOverChibiMangaLibrary(from: folder)
        let added = try books(in: container)
        defer { removeFiles(of: added) }
        #expect(added.count == 1)
        // Text has no pages to map to, so being read is what's carried over.
        #expect(added.first?.lastOpenedAt == Date(timeIntervalSinceReferenceDate: 1000))
    }

    @Test func theOriginalStaysWhileTheBookItMatchesIsNotStored() async throws {
        struct StoreIsFull: Error {}
        let picked = Picked()
        let chibi = try chibiMangaLibrary(in: picked)
        let container = try ModelContainer.chek(inMemory: true)
        defer { removeFiles(of: (try? books(in: container)) ?? []) }
        for _ in 0..<2 {
            // The second launch finds the book, still unsaved, already here.
            let failing = LibraryStore(context: container.mainContext, persist: { _ in throw StoreIsFull() })
            await failing.carryOverChibiMangaLibrary(from: chibi.folder)
        }
        #expect(try books(in: container).count == 1)
        #expect(FileManager.default.fileExists(atPath: chibi.book.path))
        #expect(ChibiMangaLibrary.pendingEntries(in: chibi.folder).count == 1)
    }

    /// A store whose "Stalled.txt" waits where it comes from until `resume` finishes.
    private func storeWithAStalledFile(_ container: ModelContainer) -> (library: LibraryStore, resume: AsyncStream<Void>.Continuation) {
        let (stalled, resume) = AsyncStream.makeStream(of: Void.self)
        let library = LibraryStore(context: container.mainContext, patience: .milliseconds(50)) { url in
            if url.lastPathComponent == "Stalled.txt" {
                for await _ in stalled {}
            }
            return try await BookImporter.stage(from: url)
        }
        return (library, resume)
    }

    @Test func aFileThatFailsAfterTheResultWasDismissedIsSaidOnce() async throws {
        let picked = Picked()
        let container = try ModelContainer.chek(inMemory: true)
        let (library, resume) = storeWithAStalledFile(container)
        library.importBooks(from: [picked.file("Stalled.txt", ""), picked.file("Empty.txt", "")])
        try await wait { library.isShowingFailures }
        #expect(library.shownFailures.map(\.fileName) == ["Empty.txt"])

        // Dismissed while the other file is still on its way: nothing more to say yet.
        library.isShowingFailures = false
        try await Task.sleep(for: .milliseconds(900))
        #expect(!library.isShowingFailures)
        #expect(library.imports.map(\.fileName) == ["Stalled.txt"])

        resume.finish()
        try await wait { library.isShowingFailures }
        #expect(library.shownFailures.map(\.fileName) == ["Stalled.txt"])
        #expect(library.imports.isEmpty)

        library.isShowingFailures = false
        try await Task.sleep(for: .milliseconds(900))
        #expect(!library.isShowingFailures)
        #expect(library.pending == ImportReport())
    }

    @Test func aFileThatFailsWhileTheResultIsUpGetsItsOwnTurn() async throws {
        let picked = Picked()
        let container = try ModelContainer.chek(inMemory: true)
        let (library, resume) = storeWithAStalledFile(container)
        library.importBooks(from: [picked.file("Stalled.txt", ""), picked.file("Empty.txt", "")])
        try await wait { library.isShowingFailures }

        resume.finish()
        try await wait { library.imports.isEmpty }
        try await Task.sleep(for: .milliseconds(200))
        // The alert that's up keeps its text; the late file waits.
        #expect(library.shownFailures.map(\.fileName) == ["Empty.txt"])
        #expect(library.pending.failures.map(\.fileName) == ["Stalled.txt"])

        library.isShowingFailures = false
        #expect(!library.isShowingFailures)
        try await wait { library.isShowingFailures }
        #expect(library.shownFailures.map(\.fileName) == ["Stalled.txt"])
        library.isShowingFailures = false
        try await Task.sleep(for: .milliseconds(900))
        #expect(!library.isShowingFailures)
        #expect(library.pending == ImportReport())
    }
}
