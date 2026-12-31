import Foundation
import Testing
@testable import Chek

/// What an import says when it's over.
struct ImportReportTests {
    @Test func booksThatWereSimplyAddedNeedNoMessage() {
        #expect(!ImportReport().needsShowing)
        #expect(!ImportReport(added: 12).needsShowing)
    }

    @Test func oneFailureIsNamedWithItsReason() {
        let report = ImportReport(failures: [
            ImportFailure(fileName: "broken.cbz", error: DisplayError(title: "Couldn't Open This Book", message: "The file may be damaged.")),
        ])
        #expect(report.needsShowing)
        #expect(report.title == "Couldn't Add This File")
        #expect(report.message == "broken.cbz\nCouldn't Open This Book\nThe file may be damaged.")
    }

    @Test func everyFileThatWasNotSimplyAddedIsListed() {
        let report = ImportReport(
            added: 3,
            alreadyInLibrary: ["Emma.epub"],
            failures: [
                ImportFailure(fileName: "a.pdf", error: DisplayError(title: "This File Is Empty", message: "Download it again.")),
                ImportFailure(fileName: "b.zip", error: DisplayError(title: "Can't Open This Book")),
            ]
        )
        #expect(report.title == "Couldn't Add Some Files")
        #expect(report.message == """
        3 books added.

        a.pdf
        This File Is Empty
        Download it again.

        b.zip
        Can't Open This Book

        Emma.epub
        Already in your library.
        """)
    }

    @Test func aFileAddedTwiceIsNotCalledAFailure() {
        let report = ImportReport(added: 1, alreadyInLibrary: ["Emma.epub", "Emma (1).epub"])
        #expect(report.needsShowing)
        #expect(report.title == "Already in Your Library")
        // Listed once under what they share, like files that fail for one reason.
        #expect(report.message == "1 book added.\n\nAlready in your library.\n\nEmma (1).epub\nEmma.epub")
    }

    @Test func filesThatFailForOneReasonAreListedUnderItInTheResult() {
        let unsupported = DisplayError(title: "Chek doesn't support this kind of file.")
        let report = ImportReport(
            added: 2,
            alreadyInLibrary: ["Emma.epub"],
            failures: ["b.cbr", "a.cbr"].map { ImportFailure(fileName: $0, error: unsupported) }
        )
        #expect(report.title == "Couldn't Add Some Files")
        #expect(report.message == "2 books added.\n\nChek doesn't support this kind of file.\n\na.cbr\nb.cbr\n\nEmma.epub\nAlready in your library.")
    }

    @Test func theImportersOwnErrorsReachTheResultInTheirOwnWords() {
        let shown = DisplayError(importing: ImportError.emptyFile)
        #expect(shown.title == "This File Is Empty")
        #expect(shown.message == "It may not have finished downloading. Download it again, then add it.")
    }

    @Test func theImportersOwnErrorsAreInPlainWords() {
        #expect(ImportError.emptyFile.errorDescription == "This File Is Empty")
        #expect(ImportError.emptyFile.recoverySuggestion == "It may not have finished downloading. Download it again, then add it.")
        #expect(ImportError.folder.errorDescription == "Chek Can't Add a Folder")
        #expect(ImportError.folder.recoverySuggestion == "Add the books inside it instead.")
    }
}
