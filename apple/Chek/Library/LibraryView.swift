import SwiftData
import SwiftUI
import UniformTypeIdentifiers

/// The books and comics on this device.
struct LibraryView: View {
    @Environment(LibraryStore.self) private var library
    @AppStorage("library.sort") private var sort = LibrarySort.recent
    @AppStorage("library.filter") private var filter = LibraryFilter.all
    @AppStorage("library.layout") private var layout = LibraryLayout.grid
    /// The books chosen while selecting, nil when not.
    @State private var selection: Set<UUID>?
    /// How many books the screen fetches, which grows as you scroll.
    @State private var limit: Int
    /// One book at most, only to know whether there's anything to select.
    @Query private var anyBook: [Book]

    /// `limit` is how many books to fetch to begin with, which only the
    /// benchmark changes, to time the screen with every book fetched.
    init(limit: Int = LibraryWindow.first) {
        _limit = State(initialValue: limit)
        var descriptor = FetchDescriptor<Book>()
        descriptor.fetchLimit = 1
        _anyBook = Query(descriptor)
    }

    /// Goes back to fetching the first books. Not while selecting: the
    /// options can change from another window, and what's selected must
    /// stay fetched for what's done to it to reach every book.
    private func startOver() {
        if selection == nil {
            limit = LibraryWindow.first
        }
    }

    var body: some View {
        NavigationStack {
            // Searching is the Search tab's, which covers this library too,
            // so there's one place to search rather than two side by side.
            LibraryContent(sort: sort, filter: filter, layout: layout, limit: $limit, selection: $selection)
                // A new order or filter starts from its own first books.
                .onChange(of: sort) { startOver() }
                .onChange(of: filter) { startOver() }
                .demoBanner()
                .navigationTitle(selection.map { $0.isEmpty ? Text("Select Items") : Text("^[\($0.count) Selected](inflect: true)") } ?? Text(filter.navigationTitle))
                .toolbar {
                    if selection != nil {
                        // Done is the trailing action, as in every sheet;
                        // what can be done to the selection sits opposite.
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Done", role: .confirm) {
                                withAnimation(.snappy) { selection = nil }
                            }
                            .filledButtonTint()
                        }
                    } else {
                        ToolbarItemGroup(placement: .primaryAction) {
                            LibraryOptionsMenu(sort: $sort, filter: $filter, layout: $layout, canSelect: !anyBook.isEmpty) {
                                withAnimation(.snappy) { selection = [] }
                            }
                            AddBooksButton()
                        }
                    }
                }
                .animation(.snappy, value: selection == nil)
                // A new book the filter hides would look like nothing was added.
                .onChange(of: library.newKinds, initial: true) {
                    guard !library.newKinds.isEmpty else { return }
                    if !library.newKinds.allSatisfy(filter.showsNew) { filter = .all }
                    library.newBooksAreShown()
                }
        }
        .dropDestination(for: URL.self) { urls, _ in
            let files = urls.filter(\.isFileURL)
            library.importBooks(from: files)
            return !files.isEmpty
        }
    }
}

/// The add button, which turns into a spinner while files are importing.
private struct AddBooksButton: View {
    @Environment(LibraryStore.self) private var library
    @Environment(AppRouter.self) private var router

    var body: some View {
        if library.imports.isEmpty {
            Button("Add Books", systemImage: "plus") {
                router.addBooks()
            }
        } else {
            ProgressView()
                .accessibilityLabel(Text("Adding ^[\(library.imports.count) book](inflect: true)"))
        }
    }
}

private struct LibraryOptionsMenu: View {
    @Binding var sort: LibrarySort
    @Binding var filter: LibraryFilter
    @Binding var layout: LibraryLayout
    let canSelect: Bool
    let select: () -> Void

    var body: some View {
        // The same More menu as a shared library's screen, so every
        // screen's extra actions are found under the same symbol.
        Menu("More", systemImage: "ellipsis") {
            Button("Select", systemImage: "checkmark.circle", action: select)
                .disabled(!canSelect)
            // Each picker is a named row showing its value, with the
            // choices a level in, as Files' menu does: a menu of three
            // nameless lists read as one long list of actions.
            Divider()
            Picker("Show", selection: $filter) {
                ForEach(LibraryFilter.allCases) { filter in
                    Text(filter.title).tag(filter)
                }
            }
            .pickerStyle(.menu)
            Picker("Sort By", selection: $sort) {
                ForEach(LibrarySort.allCases) { sort in
                    Text(sort.title).tag(sort)
                }
            }
            .pickerStyle(.menu)
            Picker("View", selection: $layout) {
                Label("Grid", systemImage: "square.grid.3x2").tag(LibraryLayout.grid)
                Label("List", systemImage: "list.bullet").tag(LibraryLayout.list)
            }
            .pickerStyle(.menu)
        }
    }
}

/// The books matching the current options. Its query is built from them,
/// so changing an option swaps the query rather than filtering in memory.
/// It fetches the first `limit` of them; see ``LibraryWindow``.
private struct LibraryContent: View {
    let sort: LibrarySort
    let filter: LibraryFilter
    let layout: LibraryLayout
    @Binding var limit: Int
    @Binding var selection: Set<UUID>?
    @Query private var books: [Book]
    @State private var bookToRemove: Book?
    @Environment(\.horizontalSizeClass) private var sizeClass
    @Environment(\.modelContext) private var context
    @Environment(AppRouter.self) private var router
    @Environment(LibraryStore.self) private var library

    init(sort: LibrarySort, filter: LibraryFilter, layout: LibraryLayout, limit: Binding<Int>, selection: Binding<Set<UUID>?>) {
        self.sort = sort
        self.filter = filter
        self.layout = layout
        _limit = limit
        _selection = selection
        _books = Query(LibraryWindow.descriptor(sort: sort, filter: filter, limit: limit.wrappedValue), animation: .default)
    }

    var body: some View {
        content
            .toolbar {
                if let selection {
                    ToolbarItem(placement: .topBarLeading) {
                        SelectionActions(
                            books: books.filter { selection.contains($0.id) },
                            // Fewer than asked for means every book is here.
                            isEverythingSelected: books.count < limit && selection.count >= books.count,
                            selectAll: selectAll,
                            selection: $selection
                        )
                    }
                }
            }
    }

    /// Selects every book the options match, not only those fetched so
    /// far, and fetches them all so what's done next reaches each one.
    private func selectAll() {
        let everything = (try? context.fetch(LibraryWindow.descriptor(sort: sort, filter: filter, limit: LibraryWindow.everything))) ?? books
        limit = LibraryWindow.everything
        selection = Set(everything.map(\.id))
    }

    /// Fetches more when `book` is the one near the end of what's here,
    /// or the last one, which is reached without passing the other when
    /// you drag the scroll indicator straight to the bottom.
    private func fetchMore(at book: Book, trigger: UUID?) {
        guard let trigger, book.id == trigger || book.id == books.last?.id else { return }
        // The books arriving are below the screen, so there's nothing to
        // animate, and animating thousands of new cells costs a hitch.
        var transaction = Transaction()
        transaction.disablesAnimations = true
        withTransaction(transaction) {
            limit = LibraryWindow.next(after: limit)
        }
    }

    private var content: some View {
        // The book whose appearing means the end of what's fetched is near.
        let trigger = LibraryWindow.triggerIndex(count: books.count, limit: limit).map { books[$0].id }
        return Group {
            if books.isEmpty, !library.imports.isEmpty {
                // The first books are on their way in, which the empty
                // library's invitation to add some shouldn't sit over.
                VStack(spacing: 14) {
                    ProgressView()
                        .controlSize(.large)
                    Text("Adding ^[\(library.imports.count) book](inflect: true)…")
                        .foregroundStyle(.secondary)
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if books.isEmpty {
                if filter == .finished {
                    EmptyState("Books you finish appear here.", systemImage: "checkmark.circle")
                } else if filter != .all {
                    EmptyState(filter == .comics ? "Comics you add appear here." : "Books you add appear here.", systemImage: "books.vertical")
                } else {
                    EmptyLibraryView()
                }
            } else {
                switch layout {
                case .grid:
                    ScrollView {
                        LazyVGrid(columns: Metrics.gridColumns(regular: sizeClass == .regular), spacing: Metrics.gridRowSpacing) {
                            ForEach(books) { book in
                                let item = PublicationItem(book)
                                Group {
                                    if selection != nil {
                                        PublicationCell(item: item)
                                            .selectable(book.id, item: item, in: $selection)
                                    } else {
                                        PublicationCell(item: item)
                                            .contextMenu {
                                                BookActions(book: book, bookToRemove: $bookToRemove)
                                            } preview: {
                                                // The cover alone lifts, as in Books,
                                                // rather than the cell and its caption.
                                                CoverView(source: item.cover, title: item.title, isFramed: false)
                                                    .frame(width: 240)
                                            }
                                            .removeBookConfirmation(book: removal(of: book))
                                    }
                                }
                                .onAppear { fetchMore(at: book, trigger: trigger) }
                            }
                        }
                        .padding(.horizontal, Metrics.margin)
                        .padding(.vertical, 8)
                    }
                case .list:
                    List(books, selection: Binding { selection ?? [] } set: { selection = selection == nil ? nil : $0 }) { book in
                        PublicationRow(item: PublicationItem(book))
                            // While selecting, a tap is the list's to
                            // select the row, not the row's to open the book.
                            .allowsHitTesting(selection == nil)
                            // VoiceOver doesn't touch, so it's told the same.
                            .accessibilityAction {
                                if selection == nil {
                                    router.open(ReadingItem(book))
                                } else if selection?.remove(book.id) == nil {
                                    selection?.insert(book.id)
                                }
                            }
                            .contextMenu {
                                BookActions(book: book, bookToRemove: $bookToRemove)
                            }
                            // Not a destructive role: that removes the row at
                            // once, before you've confirmed, and the list then
                            // disagrees with the books it shows.
                            .swipeActions(allowsFullSwipe: false) {
                                Button("Delete", systemImage: "trash") {
                                    bookToRemove = book
                                }
                                .tint(.red)
                            }
                            .removeBookConfirmation(book: removal(of: book))
                            .onAppear { fetchMore(at: book, trigger: trigger) }
                    }
                    .listStyle(.plain)
                    .environment(\.editMode, .constant(selection == nil ? .inactive : .active))
                }
            }
        }
    }

    /// The book being removed, for `book`'s own cell only, so the question
    /// points at the book you chose rather than the middle of the screen.
    private func removal(of book: Book) -> Binding<Book?> {
        Binding {
            bookToRemove?.id == book.id ? bookToRemove : nil
        } set: {
            bookToRemove = $0
        }
    }
}

/// What can be done with the selected books, all at once.
private struct SelectionActions: View {
    let books: [Book]
    let isEverythingSelected: Bool
    let selectAll: () -> Void
    @Binding var selection: Set<UUID>?
    @Environment(LibraryStore.self) private var library
    @State private var isConfirmingRemoval = false

    var body: some View {
        Menu("More", systemImage: "ellipsis") {
            if !isEverythingSelected {
                Button("Select All", systemImage: "checkmark.circle", action: selectAll)
            } else {
                Button("Deselect All", systemImage: "circle") {
                    selection = []
                }
            }
            Divider()
            Button("Mark as Finished", systemImage: "checkmark.circle") {
                library.markFinished(books)
                selection = nil
            }
            .disabled(books.isEmpty || books.allSatisfy { $0.finishedAt != nil })
            Button("Mark as Unread", systemImage: "circle") {
                library.markUnread(books)
                selection = nil
            }
            .disabled(books.isEmpty || books.allSatisfy { $0.lastOpenedAt == nil && $0.finishedAt == nil })
            Divider()
            Button("Delete…", systemImage: "trash", role: .destructive) {
                isConfirmingRemoval = true
            }
            .disabled(books.isEmpty)
        }
        .confirmationDialog(
            "Delete ^[\(books.count) Book](inflect: true)?",
            isPresented: $isConfirmingRemoval,
            titleVisibility: .visible
        ) {
            Button("Delete", role: .destructive) {
                library.remove(books)
                selection = nil
            }
        } message: {
            Text("Their files and reading positions are deleted from this device.")
        }
    }
}

extension View {
    /// Makes a grid cell pick `id` in and out of `selection` when tapped,
    /// instead of opening, and shows whether it's picked.
    fileprivate func selectable(_ id: UUID, item: PublicationItem, in selection: Binding<Set<UUID>?>) -> some View {
        modifier(SelectableCell(id: id, item: item, selection: selection))
    }
}

private struct SelectableCell: ViewModifier {
    let id: UUID
    let item: PublicationItem
    @Binding var selection: Set<UUID>?
    @Environment(AppearanceSettings.self) private var appearance

    private var isSelected: Bool { selection?.contains(id) ?? false }

    func body(content: Content) -> some View {
        content
            .opacity(isSelected ? 1 : 0.7)
            .overlay(alignment: .topTrailing) {
                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                    .font(.title2)
                    .symbolRenderingMode(.palette)
                    .foregroundStyle(.white, isSelected ? AnyShapeStyle(appearance.theme.fill) : AnyShapeStyle(Color.black.opacity(0.35)))
                    .shadow(radius: 1)
                    .padding(6)
            }
            // Over the cell, so the tap is this and not the open.
            .overlay {
                Color.clear
                    .contentShape(.rect)
                    .onTapGesture(perform: toggle)
            }
            // One element that selects. VoiceOver presses the cell's own
            // button otherwise, under the overlay, and opens the book.
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text(item.title))
            .accessibilityValue(Text(item.status.caption ?? item.subtitle ?? ""))
            .accessibilityAddTraits(isSelected ? [.isButton, .isSelected] : .isButton)
            .accessibilityAction(.default, toggle)
    }

    private func toggle() {
        withAnimation(.snappy) {
            if isSelected {
                selection?.remove(id)
            } else {
                selection?.insert(id)
            }
        }
    }
}

/// Shown until the first book is added.
private struct EmptyLibraryView: View {
    @Environment(AppRouter.self) private var router

    var body: some View {
        EmptyState(
            "[Add books](chek-action://add) and comics from Files or iCloud Drive. They're stored on this device.",
            systemImage: "books.vertical",
            actions: ["add": { router.addBooks() }]
        )
    }
}
