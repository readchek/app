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
}
