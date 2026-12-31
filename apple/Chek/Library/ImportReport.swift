import Foundation

/// A file that couldn't be added to the library, and why.
struct ImportFailure: Identifiable, Hashable {
    let id = UUID()
    var fileName: String
    var error: DisplayError
}

/// What became of the files added since the result was last shown: how
/// many became books, which were in the library already, and which
/// couldn't be added.
struct ImportReport: Equatable {
    var added = 0
    /// The names of files that were already books in the library.
    var alreadyInLibrary: [String] = []
    var failures: [ImportFailure] = []

    /// Books that were simply added need no message; the library shows them.
    var needsShowing: Bool {
        !alreadyInLibrary.isEmpty || !failures.isEmpty
    }

    var title: String {
        if failures.count == 1 {
            String(localized: "Couldn't Add This File")
        } else if failures.isEmpty, !alreadyInLibrary.isEmpty {
            String(localized: "Already in Your Library")
        } else {
            String(localized: "Couldn't Add Some Files")
        }
    }

    /// Every file that wasn't simply added, under what happened to it.
    /// Files that share a reason are listed under it once.
    var message: String {
        var parts: [String] = []
        if added > 0 {
            parts.append(added == 1 ? String(localized: "1 book added.") : String(localized: "\(added) books added."))
        }
        if !failures.isEmpty {
            parts.append(LibraryStore.summary(of: failures))
        }
        if !alreadyInLibrary.isEmpty {
            let already = DisplayError(title: String(localized: "Already in your library."))
            parts.append(LibraryStore.summary(of: alreadyInLibrary.map { ImportFailure(fileName: $0, error: already) }))
        }
        return parts.joined(separator: "\n\n")
    }
}

/// What the importer itself finds wrong with a file, before the reader
/// is asked to open it.
nonisolated enum ImportError: LocalizedError, Equatable {
    case emptyFile
    case folder

    var errorDescription: String? {
        switch self {
        case .emptyFile: String(localized: "This File Is Empty")
        case .folder: String(localized: "Chek Can't Add a Folder")
        }
    }

    var recoverySuggestion: String? {
        switch self {
        case .emptyFile: String(localized: "It may not have finished downloading. Download it again, then add it.")
        case .folder: String(localized: "Add the books inside it instead.")
        }
    }
}
