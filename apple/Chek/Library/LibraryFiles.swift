import Foundation

/// A book already in the library, as an import needs to know it to tell
/// whether a file is the same book again.
nonisolated struct LibraryFile: Sendable, Equatable {
    var id: UUID
    var url: URL
    /// The size on record, or zero when it was never known.
    var size: Int64
}

/// Where imported books live: one folder per book in Application Support,
/// holding the book's file and its cover thumbnail.
nonisolated enum LibraryFiles {
    static var root: URL {
        URL.applicationSupportDirectory.appending(path: "Library", directoryHint: .isDirectory)
    }

    /// Where a file is copied and checked before its folder moves into
    /// ``root``, so a copy that stops halfway is never taken for a book.
    /// Nothing here is a book yet, and all of it is removed at launch.
    static var staging: URL {
        URL.temporaryDirectory.appending(path: "Imports", directoryHint: .isDirectory)
    }

    static let coverName = "cover.jpg"

    static func folder(for id: UUID) -> URL {
        root.appending(path: id.uuidString, directoryHint: .isDirectory)
    }

    static func coverURL(for id: UUID) -> URL {
        folder(for: id).appending(path: coverName)
    }

    static func remove(_ id: UUID) {
        try? FileManager.default.removeItem(at: folder(for: id))
    }

    /// The name a book's file gets in its folder: the name it came with,
    /// unless that's the cover's, which would let one overwrite the other.
    static func storedName(for fileName: String) -> String {
        fileName.caseInsensitiveCompare(coverName) == .orderedSame ? "book-\(fileName)" : fileName
    }

    /// The book whose file is `file`, byte for byte, if there is one.
    /// Only books of the same size are read, so a new file costs nothing.
    static func duplicate(of file: URL, in books: [LibraryFile]) -> LibraryFile? {
        let manager = FileManager.default
        guard let size = fileSize(of: file) else { return nil }
        return books.first { book in
            // The size on record narrows the search; the files decide.
            (book.size == size || book.size <= 0)
                && fileSize(of: book.url) == size
                && manager.contentsEqual(atPath: file.path, andPath: book.url.path)
        }
    }

    static func fileSize(of file: URL) -> Int64? {
        let attributes = try? FileManager.default.attributesOfItem(atPath: file.path)
        return (attributes?[.size] as? NSNumber)?.int64Value
    }

    /// Removes what imports left in `folder` when the app was closed
    /// partway through them.
    static func clearStaging(_ folder: URL = staging) {
        try? FileManager.default.removeItem(at: folder)
    }

    /// Clears ``staging`` the first time it's called and never again, so
    /// it can't take a file that's just arriving for a leftover.
    static func clearStagingAtLaunch() {
        _ = clearedAtLaunch
    }

    private static let clearedAtLaunch: Void = clearStaging()

    /// Whether `file` is a copy iOS made for the app when another app
    /// sent it over with "Open in". Those land in Documents/Inbox, and stay
    /// there taking space unless the app removes them.
    static func isInboxCopy(_ file: URL, documents: URL = .documentsDirectory) -> Bool {
        let inbox = documents.appending(path: "Inbox", directoryHint: .isDirectory).standardizedFileURL.resolvingSymlinksInPath().path
        let folder = file.deletingLastPathComponent().standardizedFileURL.resolvingSymlinksInPath().path
        return folder == inbox
    }
}
