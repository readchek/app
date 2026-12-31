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
            ImportFailure(fileName: "broken.cbz", title: "Couldn't Open This Book", message: "The file may be damaged."),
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
                ImportFailure(fileName: "a.pdf", title: "This File Is Empty", message: "Download it again."),
                ImportFailure(fileName: "b.zip", title: "Can't Open This Book", message: nil),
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
        #expect(report.message == "1 book added.\n\nEmma.epub\nAlready in your library.\n\nEmma (1).epub\nAlready in your library.")
    }

    @Test func theImportersOwnErrorsAreInPlainWords() {
        #expect(ImportError.emptyFile.errorDescription == "This File Is Empty")
        #expect(ImportError.emptyFile.recoverySuggestion == "It may not have finished downloading. Download it again, then add it.")
        #expect(ImportError.folder.errorDescription == "Chek Can't Add a Folder")
        #expect(ImportError.folder.recoverySuggestion == "Add the books inside it instead.")
    }
}
