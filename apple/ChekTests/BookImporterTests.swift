import ChekReader
import Foundation
import Testing
@testable import Chek

/// What the importer does around a file: the copy, the check that it's a
/// book, and what's left when it isn't.
struct BookImporterTests {
    /// A folder to pick files from, a library and its staging folder, all
    /// removed when the test ends.
    private final class Place {
        let root = FileManager.default.temporaryDirectory.appending(path: "ChekTests-\(UUID().uuidString)", directoryHint: .isDirectory)
        var picked: URL { root.appending(path: "Picked", directoryHint: .isDirectory) }
        var library: URL { root.appending(path: "Library", directoryHint: .isDirectory) }
        var staging: URL { root.appending(path: "Imports", directoryHint: .isDirectory) }
        var books: [LibraryFile] = []

        init() {
            ReaderFormats.registerDefaults()
            try? FileManager.default.createDirectory(at: picked, withIntermediateDirectories: true)
        }

        deinit {
            try? FileManager.default.removeItem(at: root)
        }

        func file(_ name: String, _ contents: Data) -> URL {
            let url = picked.appending(path: name)
            try? contents.write(to: url)
            return url
        }

        /// Imports as the store does: each file sees the books added before it.
        func add(_ source: URL) async throws -> ImportOutcome {
            let outcome = try await BookImporter.importBook(from: source, existing: books, staging: staging, library: library)
            if case .added(let book) = outcome {
                let url = library.appending(path: book.id.uuidString).appending(path: book.fileName)
                books.append(LibraryFile(id: book.id, url: url, size: book.fileSize))
            }
            return outcome
        }

        func names(in folder: URL) -> [String] {
            ((try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? []).sorted()
        }
    }

    private let words = Data("It is a truth universally acknowledged.\n".utf8)

    @Test func aBookIsCopiedIntoAFolderOfItsOwn() async throws {
        let place = Place()
        let source = place.file("Emma.txt", words)
        guard case .added(let book) = try await place.add(source) else {
            Issue.record("The file should have been added.")
            return
        }
        #expect(book.title == "Emma")
        #expect(book.fileName == "Emma.txt")
        #expect(book.fileSize == Int64(words.count))
        #expect(try Data(contentsOf: place.books[0].url) == words)
        #expect(place.names(in: place.library) == [book.id.uuidString])
        #expect(place.names(in: place.staging).isEmpty)
        // The file it came from is still where it was.
        #expect(try Data(contentsOf: source) == words)
    }

    @Test func theSameFileTwiceIsOneBook() async throws {
        let place = Place()
        guard case .added(let first) = try await place.add(place.file("emma.txt", words)) else {
            Issue.record("The file should have been added.")
            return
        }
        // Whatever it's called the second time.
        guard case .alreadyInLibrary(let id) = try await place.add(place.file("emma (1).txt", words)) else {
            Issue.record("The same file should not be added twice.")
            return
        }
        #expect(id == first.id)
        #expect(place.names(in: place.library) == [first.id.uuidString])
        #expect(place.names(in: place.staging).isEmpty)
        #expect(try Data(contentsOf: place.books[0].url) == words)
    }

    @Test func theSameNameWithOtherWordsIsAnotherBook() async throws {
        let place = Place()
        _ = try await place.add(place.file("notes.txt", Data("first words".utf8)))
        _ = try await place.add(place.file("notes.txt", Data("other words".utf8)))
        #expect(place.books.count == 2)
        #expect(place.names(in: place.library).count == 2)
    }

    @Test func anEmptyFileSaysSoAndLeavesNothing() async {
        let place = Place()
        await #expect(throws: ImportError.emptyFile) {
            try await place.add(place.file("empty.epub", Data()))
        }
        #expect(place.names(in: place.library).isEmpty)
        #expect(place.names(in: place.staging).isEmpty)
    }

    @Test func aFolderSaysSoAndLeavesNothing() async {
        let place = Place()
        let folder = place.picked.appending(path: "Comics", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        await #expect(throws: ImportError.folder) {
            try await place.add(folder)
        }
        #expect(place.names(in: place.library).isEmpty)
        #expect(place.names(in: place.staging).isEmpty)
    }

    @Test func aFileThatIsGoneFailsAndLeavesNothing() async {
        let place = Place()
        await #expect(throws: (any Error).self) {
            try await place.add(place.picked.appending(path: "moved away.epub"))
        }
        #expect(place.names(in: place.library).isEmpty)
        #expect(place.names(in: place.staging).isEmpty)
    }

    @Test func aFileTheReaderCanNotOpenFailsAndLeavesNothing() async {
        let place = Place()
        // Cut short: the start of a ZIP and nothing after it.
        let damaged = Data([0x50, 0x4B, 0x03, 0x04]) + Data(repeating: 0xFF, count: 200)
        await #expect(throws: ReaderError.self) {
            try await place.add(place.file("cut short.epub", damaged))
        }
        #expect(place.names(in: place.library).isEmpty)
        #expect(place.names(in: place.staging).isEmpty)
    }

    @Test func aBadFileDoesNotStopTheOnesAfterIt() async {
        let place = Place()
        let files = [
            place.file("one.txt", Data("one".utf8)),
            place.file("broken.epub", Data([0x50, 0x4B, 0x03, 0x04, 0x00])),
            place.file("empty.pdf", Data()),
            place.file("one again.txt", Data("one".utf8)),
            place.file("two.md", Data("# Two\n".utf8)),
        ]
        var results: [String] = []
        for file in files {
            do {
                switch try await place.add(file) {
                case .added: results.append("added")
                case .alreadyInLibrary: results.append("already")
                }
            } catch {
                results.append("failed")
            }
        }
        #expect(results == ["added", "failed", "failed", "already", "added"])
        #expect(place.names(in: place.library).count == 2)
        #expect(place.names(in: place.staging).isEmpty)
    }

    @Test func oddNamesAreKeptAndStayInsideTheLibrary() async throws {
        let place = Place()
        let names = [
            "📚 книга 本.txt", "a:b.txt", String(repeating: "x", count: 200) + ".txt", "cover.jpg.txt",
            // Only an extension, a leading dot, and as long as a name can be.
            ".txt", ".hidden.txt", String(repeating: "x", count: 251) + ".txt",
        ]
        for (index, name) in names.enumerated() {
            guard case .added(let book) = try await place.add(place.file(name, Data("words \(index)".utf8))) else {
                Issue.record("\(name) should have been added.")
                continue
            }
            #expect(book.fileName == name)
            #expect(FileManager.default.fileExists(atPath: place.library.appending(path: book.id.uuidString).appending(path: name).path))
        }
        #expect(place.names(in: place.library).count == names.count)
        #expect(place.names(in: place.staging).isEmpty)
    }

    @Test func twoCopiesFetchedAtOnceStillMakeOneBook() async throws {
        let place = Place()
        // Both are fetched and read before either joins the library, as when picked together.
        let first = try await BookImporter.read(BookImporter.stage(from: place.file("emma.txt", words), staging: place.staging))
        let second = try await BookImporter.read(BookImporter.stage(from: place.file("emma copy.txt", words), staging: place.staging))
        guard case .added(let book) = try await BookImporter.add(first, existing: [], library: place.library) else {
            Issue.record("The first copy should have been added.")
            return
        }
        let added = LibraryFile(id: book.id, url: place.library.appending(path: book.id.uuidString).appending(path: book.fileName), size: book.fileSize)
        guard case .alreadyInLibrary(let id) = try await BookImporter.add(second, existing: [added], library: place.library) else {
            Issue.record("The second copy should not have been added.")
            return
        }
        #expect(id == book.id)
        #expect(place.names(in: place.library) == [book.id.uuidString])
        #expect(place.names(in: place.staging).isEmpty)
    }
}
