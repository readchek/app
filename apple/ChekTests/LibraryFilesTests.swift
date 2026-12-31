import Foundation
import Testing
@testable import Chek

/// The file work around an import: telling a book that's already in the
/// library, and what's left behind.
struct LibraryFilesTests {
    private func temporaryRoot() -> URL {
        let root = FileManager.default.temporaryDirectory.appending(path: "ChekTests-\(UUID().uuidString)", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        return root
    }

    private func write(_ text: String, to url: URL) throws -> URL {
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data(text.utf8).write(to: url)
        return url
    }

    @Test func aBookFileNeverTakesTheCoversName() {
        #expect(LibraryFiles.storedName(for: "Emma.epub") == "Emma.epub")
        #expect(LibraryFiles.storedName(for: "cover.jpg") == "book-cover.jpg")
        #expect(LibraryFiles.storedName(for: "Cover.JPG") == "book-Cover.JPG")
        #expect(LibraryFiles.storedName(for: "📚 книга: 本.cbz") == "📚 книга: 本.cbz")
    }

    @Test func findsTheBookAFileAlreadyIs() throws {
        let root = temporaryRoot()
        defer { try? FileManager.default.removeItem(at: root) }
        let first = LibraryFile(id: UUID(), url: try write("the same words", to: root.appending(path: "one/Emma.epub")), size: 14)
        let second = LibraryFile(id: UUID(), url: try write("not the same!!", to: root.appending(path: "two/Emma.epub")), size: 14)
        // Whatever the file is called this time.
        let again = try write("the same words", to: root.appending(path: "Emma (1).epub"))
        #expect(LibraryFiles.duplicate(of: again, in: [second, first]) == first)
    }

    @Test func sameNameAndSizeWithOtherWordsIsAnotherBook() throws {
        let root = temporaryRoot()
        defer { try? FileManager.default.removeItem(at: root) }
        let book = LibraryFile(id: UUID(), url: try write("the same words", to: root.appending(path: "one/Emma.epub")), size: 14)
        let other = try write("other words 14", to: root.appending(path: "Emma.epub"))
        #expect(LibraryFiles.duplicate(of: other, in: [book]) == nil)
    }

    @Test func aBookWithNoSizeOnRecordIsStillFound() throws {
        let root = temporaryRoot()
        defer { try? FileManager.default.removeItem(at: root) }
        let book = LibraryFile(id: UUID(), url: try write("words", to: root.appending(path: "one/a.txt")), size: 0)
        let again = try write("words", to: root.appending(path: "a.txt"))
        #expect(LibraryFiles.duplicate(of: again, in: [book]) == book)
    }

    @Test func aBookWhoseFileIsGoneIsNoDuplicate() throws {
        let root = temporaryRoot()
        defer { try? FileManager.default.removeItem(at: root) }
        let gone = LibraryFile(id: UUID(), url: root.appending(path: "gone/a.txt"), size: 5)
        let file = try write("words", to: root.appending(path: "a.txt"))
        #expect(LibraryFiles.duplicate(of: file, in: [gone]) == nil)
        #expect(LibraryFiles.duplicate(of: root.appending(path: "missing.txt"), in: [gone]) == nil)
    }

    @Test func readsAFilesSize() throws {
        let root = temporaryRoot()
        defer { try? FileManager.default.removeItem(at: root) }
        #expect(LibraryFiles.fileSize(of: try write("", to: root.appending(path: "empty.epub"))) == 0)
        #expect(LibraryFiles.fileSize(of: try write("12345", to: root.appending(path: "five.txt"))) == 5)
        #expect(LibraryFiles.fileSize(of: root.appending(path: "missing")) == nil)
    }

    @Test func clearsWhatAnInterruptedImportLeft() throws {
        let root = temporaryRoot()
        defer { try? FileManager.default.removeItem(at: root) }
        let staging = root.appending(path: "Imports", directoryHint: .isDirectory)
        _ = try write("half a book", to: staging.appending(path: "\(UUID().uuidString)/Emma.epub"))
        let book = try write("a book", to: root.appending(path: "Library/one/Emma.epub"))

        LibraryFiles.clearStaging(staging)

        #expect(!FileManager.default.fileExists(atPath: staging.path))
        #expect(try Data(contentsOf: book) == Data("a book".utf8))
        // Nothing to clear is fine too.
        LibraryFiles.clearStaging(staging)
    }

    @Test func onlyFilesInTheInboxAreCopiesMadeForTheApp() {
        let documents = URL(filePath: "/var/mobile/Containers/Data/Application/X/Documents", directoryHint: .isDirectory)
        #expect(LibraryFiles.isInboxCopy(documents.appending(path: "Inbox/Emma.epub"), documents: documents))
        #expect(!LibraryFiles.isInboxCopy(documents.appending(path: "Emma.epub"), documents: documents))
        #expect(!LibraryFiles.isInboxCopy(documents.appending(path: "imports/Emma.epub"), documents: documents))
        #expect(!LibraryFiles.isInboxCopy(documents.appending(path: "Inbox/Folder/Emma.epub"), documents: documents))
        #expect(!LibraryFiles.isInboxCopy(URL(filePath: "/private/var/mobile/Library/Mobile Documents/Inbox/Emma.epub"), documents: documents))
    }
}
