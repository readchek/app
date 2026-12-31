import Foundation

/// A file that couldn't be added to the library, and why.
nonisolated struct ImportFailure: Hashable, Sendable {
    var fileName: String
    /// What went wrong, already in words for people.
    var title: String
    var message: String?
}

/// What became of every file added since the result was last shown: how
/// many became books, which were in the library already, and which
/// couldn't be added.
nonisolated struct ImportReport: Equatable, Sendable {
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

    /// Every file that wasn't simply added, each with what happened to it.
    var message: String {
        var parts: [String] = []
        if added > 0 {
            parts.append(added == 1 ? String(localized: "1 book added.") : String(localized: "\(added) books added."))
        }
        parts += failures.map { failure in
            [failure.fileName, failure.title, failure.message].compactMap(\.self).joined(separator: "\n")
        }
        let already = String(localized: "Already in your library.")
        parts += alreadyInLibrary.map { "\($0)\n\(already)" }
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
