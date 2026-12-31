import SwiftUI

extension View {
    /// Shows what became of the files someone added, wherever the import
    /// started: which couldn't be added and why, and which were already
    /// in the library.
    func importFailureAlert() -> some View {
        modifier(ImportFailureAlert())
    }
}

/// Split out so the root view doesn't redraw when an import ends.
private struct ImportFailureAlert: ViewModifier {
    @Environment(LibraryStore.self) private var library

    func body(content: Content) -> some View {
        @Bindable var library = library
        content
            .alert(library.shownReport.title, isPresented: $library.isShowingFailures) {
                Button("OK") {}
            } message: {
                Text(library.shownReport.message)
            }
    }
}
