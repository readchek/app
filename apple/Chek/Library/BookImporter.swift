import ChekReader
import Foundation
import ImageIO
import PDFKit
import UniformTypeIdentifiers

/// What an import found out about a book, ready to store as a ``Book``.
nonisolated struct ImportedBook: Sendable {
    var id: UUID
    var title: String
    var authors: String
    var formatName: String
    var kind: PublicationKind
    var seriesTitle: String?
    var seriesPosition: Double?
    var fileName: String
    var fileSize: Int64
    var hasCover: Bool
    /// Where to start reading, as Locator JSON, for a book carried over
    /// with a place already kept.
    var location: Data?
    var progress: Double?
}

/// How one file's import ended, when it didn't fail.
nonisolated enum ImportOutcome: Sendable {
    case added(ImportedBook)
    /// The same file was added before. The book with this id is kept as it
    /// is, with its reading position.
    case alreadyInLibrary(UUID)
}

/// A file copied into a staging folder of its own, not yet known to be a book.
nonisolated struct StagedFile: Sendable {
    var folder: URL
    var file: URL
    /// The name it came with, without its extension, for a title.
    var sourceName: String
}

/// A staged file the reader could open, with what it found, ready to
/// move into the library.
nonisolated struct StagedBook: Sendable {
    var book: ImportedBook
    var folder: URL
    var file: URL
}

/// Copies books into the library and reads their metadata and covers.
nonisolated enum BookImporter {
    /// The file types the library offers to import. The reader detects the
    /// real format from the file's bytes, so a ZIP is accepted too: comics
    /// and FictionBooks are often saved as plain `.zip` files.
    static let contentTypes: [UTType] = [
        .epub, .pdf, .plainText, .zip,
        UTType(importedAs: "net.daringfireball.markdown"),
        UTType(importedAs: "com.readchek.cbz"),
        UTType(importedAs: "com.readchek.cbt"),
        UTType(importedAs: "com.readchek.mobi"),
        UTType(importedAs: "com.readchek.azw3"),
        UTType(importedAs: "com.readchek.fb2"),
        UTType(importedAs: "com.readchek.fbz"),
    ]

    private static let coverPixelSize = 600

    /// Copies the file at `source` into the library and opens it once to
    /// check it can be read: ``stage(from:staging:)``, then
    /// ``read(_:page:)``, then ``add(_:existing:library:)``.
    ///
    /// The copy is made and checked in a folder of its own under
    /// `staging`, which becomes the book's folder in `library` only once
    /// everything in it is ready. So a copy that fails, a file the reader
    /// can't open, or the app closing partway leaves no half-made book,
    /// and the same file can be added again. The file at `source` is
    /// never changed. On the device a copy shares the original's storage,
    /// so it takes no extra space while both exist.
    ///
    /// A file whose bytes are already one of the `existing` books isn't
    /// added again. `page` is a zero-based page to start a comic or PDF at.
    ///
    /// Throws the reader's error when the file isn't a publication the
    /// reader can open.
    @concurrent
    static func importBook(
        from source: URL,
        page: Int? = nil,
        existing: [LibraryFile] = [],
        staging: URL = LibraryFiles.staging,
        library: URL = LibraryFiles.root
    ) async throws -> ImportOutcome {
        let staged = try await stage(from: source, staging: staging)
        let read = try await read(staged, page: page)
        return try await add(read, existing: existing, library: library)
    }

    /// Copies the file at `source` into a folder of its own under
    /// `staging`. This is the step that waits on wherever the file comes
    /// from, such as a download from iCloud, and it touches nothing in
    /// the library, so any number can run at once and one that stalls
    /// holds back no other file.
    ///
    /// Leaves nothing behind when it throws.
    @concurrent
    static func stage(from source: URL, staging: URL = LibraryFiles.staging) async throws -> StagedFile {
        let folder = staging.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let file = folder.appending(path: LibraryFiles.storedName(for: source.lastPathComponent))

        // Files picked from other apps or providers are only readable while
        // their security scope is open.
        let scoped = source.startAccessingSecurityScopedResource()
        defer {
            if scoped { source.stopAccessingSecurityScopedResource() }
        }

        do {
            if (try? source.resourceValues(forKeys: [.isDirectoryKey]).isDirectory) == true {
                throw ImportError.folder
            }
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try FileManager.default.copyItem(at: source, to: file)
            if LibraryFiles.fileSize(of: file) == 0 {
                throw ImportError.emptyFile
            }
        } catch {
            try? FileManager.default.removeItem(at: folder)
            throw error
        }
        return StagedFile(folder: folder, file: file, sourceName: source.deletingPathExtension().lastPathComponent)
    }

    /// Opens a staged file with the reader to check it's a publication,
    /// and reads its title and cover. This is the step that takes memory,
    /// so run only a few at a time.
    ///
    /// Removes the staged file when it throws.
    @concurrent
    static func read(_ staged: StagedFile, page: Int? = nil) async throws -> StagedBook {
        do {
            let publication = try await Publication.open(.file(staged.file))
            let hasCover = await writeCover(of: publication, file: staged.file, to: staged.folder.appending(path: LibraryFiles.coverName))
            let start = page.flatMap { startLocator(in: publication, file: staged.file, page: $0) }
            let book = ImportedBook(
                id: UUID(),
                title: displayTitle(publication.metadata.title, fileName: staged.sourceName),
                authors: publication.metadata.authors.map(\.name).formatted(.list(type: .and)),
                formatName: shortName(of: publication.format),
                kind: [.cbz, .cbt, .cbr, .cb7].contains(publication.format) ? .comic : .book,
                seriesTitle: publication.metadata.series?.name,
                seriesPosition: publication.metadata.series?.position,
                fileName: staged.file.lastPathComponent,
                fileSize: LibraryFiles.fileSize(of: staged.file) ?? 0,
                hasCover: hasCover,
                location: start.flatMap { try? JSONEncoder().encode($0) },
                progress: start?.locations.totalProgression
            )
            return StagedBook(book: book, folder: staged.folder, file: staged.file)
        } catch {
            try? FileManager.default.removeItem(at: staged.folder)
            throw error
        }
    }

    /// Moves a staged book's folder into `library`, unless its file is
    /// already one of the `existing` books, byte for byte.
    ///
    /// Call this for one book at a time, with the books as they are then:
    /// that is what keeps two copies of one file, picked together, from
    /// both being added.
    ///
    /// Nothing is left in staging either way, or when it throws.
    @concurrent
    static func add(_ staged: StagedBook, existing: [LibraryFile], library: URL = LibraryFiles.root) async throws -> ImportOutcome {
        defer {
            // Gone already when it became the book's folder.
            try? FileManager.default.removeItem(at: staged.folder)
        }
        if let same = LibraryFiles.duplicate(of: staged.file, in: existing) {
            return .alreadyInLibrary(same.id)
        }
        // Only a finished folder is ever seen among the books.
        try FileManager.default.createDirectory(at: library, withIntermediateDirectories: true)
        try FileManager.default.moveItem(at: staged.folder, to: library.appending(path: staged.book.id.uuidString, directoryHint: .isDirectory))
        return .added(staged.book)
    }

    /// A position at the start of zero-based `page`, as the comic and PDF
    /// navigators write them. Reflowable books have no fixed pages, so
    /// they start from the beginning.
    private static func startLocator(in publication: Publication, file: URL, page: Int) -> Locator? {
        guard page > 0 else { return nil }
        if publication.format == .pdf {
            guard let link = publication.readingOrder.first,
                  let count = PDFDocument(url: file)?.pageCount,
                  count > 0
            else { return nil }
            let index = min(page, count - 1)
            let progression = Double(index) / Double(count)
            return Locator(
                href: link.path,
                mediaType: "application/pdf",
                locations: Locator.Locations(fragments: ["page=\(index + 1)"], progression: progression, totalProgression: progression)
            )
        }
        let pages = publication.readingOrder
        guard pages.allSatisfy({ $0.mediaType?.hasPrefix("image/") == true }), !pages.isEmpty else { return nil }
        let index = min(page, pages.count - 1)
        guard var locator = publication.locator(for: pages[index]) else { return nil }
        locator.locations.progression = 0
        locator.locations.totalProgression = Double(index) / Double(pages.count)
        return locator
    }

    /// The publication's title, or one made from its file name when it has
    /// none or only repeats the file name, as comic archives often do.
    static func displayTitle(_ title: String?, fileName: String) -> String {
        guard let title, !title.isEmpty, title != fileName else {
            return self.title(fromFileName: fileName)
        }
        return title
    }

    /// A short label for the format, such as "CBZ", that fits under a cover.
    static func shortName(of format: ReaderFormat) -> String {
        switch format {
        case .plainText: String(localized: "Text")
        case .markdown: "Markdown"
        case .fb2, .fb2Zip: "FB2"
        default: format.fileExtensions.first?.uppercased() ?? format.name
        }
    }

    /// A readable title from a file name such as `birds-eye_vol_01`, for
    /// publications that don't name themselves.
    static func title(fromFileName name: String) -> String {
        // Underscores always break words; a dot or hyphen does unless it
        // sits between digits, as in "3.0" or "1-2".
        let characters = Array(name)
        var spaced = ""
        for (index, character) in characters.enumerated() {
            let inNumber = index > 0 && index + 1 < characters.count
                && characters[index - 1].isNumber && characters[index + 1].isNumber
            let isBreak = character == "_" || ((character == "." || character == "-") && !inNumber)
            spaced.append(isBreak ? " " : character)
        }
        let words = spaced.split(separator: " ", omittingEmptySubsequences: true)
        guard !words.isEmpty else { return name }
        // Keep words that already have capitals, such as "MURAI" or "iPad",
        // and leave the small words of a title small, as in "Pride and
        // Prejudice", except at the start.
        return words.enumerated().map { index, word in
            if word.contains(where: \.isUppercase) {
                return String(word)
            }
            if index > 0, Self.smallWords.contains(String(word)) {
                return String(word)
            }
            return word.prefix(1).uppercased() + word.dropFirst()
        }
        .joined(separator: " ")
    }

    /// Words a title keeps in lowercase unless they begin it.
    private static let smallWords: Set<String> = ["a", "an", "and", "as", "at", "but", "by", "for", "in", "of", "on", "or", "the", "to", "vs"]

    /// Saves a thumbnail of the book's cover, falling back to the first
    /// page for comics and PDFs. Returns whether there was a cover.
    private static func writeCover(of publication: Publication, file: URL, to url: URL) async -> Bool {
        if publication.format == .pdf {
            guard let page = PDFDocument(url: file)?.page(at: 0),
                  let image = page.thumbnail(of: CGSize(width: coverPixelSize, height: coverPixelSize), for: .cropBox).cgImage
            else { return false }
            return write(image, to: url)
        }

        let firstImage = publication.readingOrder.first { $0.mediaType?.hasPrefix("image/") == true }
        guard let link = publication.cover ?? firstImage,
              let data = try? await publication.data(at: link.href),
              let source = CGImageSourceCreateWithData(data as CFData, nil)
        else { return false }

        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: coverPixelSize,
        ]
        guard let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else {
            return false
        }
        return write(image, to: url)
    }

    private static func write(_ image: CGImage, to url: URL) -> Bool {
        guard let destination = CGImageDestinationCreateWithURL(url as CFURL, UTType.jpeg.identifier as CFString, 1, nil) else {
            return false
        }
        CGImageDestinationAddImage(destination, image, [kCGImageDestinationLossyCompressionQuality: 0.85] as CFDictionary)
        return CGImageDestinationFinalize(destination)
    }
}
