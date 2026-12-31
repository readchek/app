import Foundation

/// The books someone imported into Chibi Manga, which Chek replaces as an
/// update with the same bundle id, so they're still in the app's Documents
/// folder after updating.
///
/// Chibi Manga kept them in `Documents/imports`, listed in
/// `.library.json` with the page each was left on. Chek copies each book
/// into its own library and removes Chibi Manga's file once the book is
/// stored, then renames the list so it isn't read again. If the app is
/// closed partway, the books not yet carried over are still listed with
/// their files, and the next launch goes on with them.
nonisolated enum ChibiMangaLibrary {
    /// One book as Chibi Manga listed it. Only what Chek carries over is
    /// decoded, so other fields changing between versions doesn't matter.
    struct Entry: Decodable, Sendable {
        var fileName: String
        /// Zero-based.
        var currentPage: Int
        /// Seconds since 2001, as `JSONEncoder` writes dates by default.
        var lastReadAt: Date?
    }

    static var folder: URL {
        URL.documentsDirectory.appending(path: "imports", directoryHint: .isDirectory)
    }

    private static func list(in folder: URL) -> URL {
        folder.appending(path: ".library.json")
    }

    /// The books still waiting to be carried over, whose files exist, or
    /// none once they have been.
    static func pendingEntries(in folder: URL = folder) -> [Entry] {
        guard let data = try? Data(contentsOf: list(in: folder)),
              let entries = try? JSONDecoder().decode([Entry].self, from: data)
        else { return [] }
        return entries.filter { FileManager.default.fileExists(atPath: file(for: $0, in: folder).path) }
    }

    /// Where an entry's book is now. Chibi Manga stored absolute paths, which
    /// point into the old app container, so the file is found by name.
    static func file(for entry: Entry, in folder: URL = folder) -> URL {
        folder.appending(path: entry.fileName)
    }

    /// Marks the list as carried over. It's renamed rather than deleted, so
    /// a book that couldn't be read stays on the device with its place on
    /// record.
    static func finish(in folder: URL = folder) {
        let done = folder.appending(path: ".library.imported-into-chek.json")
        try? FileManager.default.removeItem(at: done)
        try? FileManager.default.moveItem(at: list(in: folder), to: done)
    }
}
