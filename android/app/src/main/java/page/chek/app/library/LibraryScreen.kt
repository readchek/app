package page.chek.app.library

import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.animateColorAsState

import kotlinx.coroutines.launch
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.SwipeToDismissBox
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TopAppBar
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import page.chek.app.shared.gridCoverMinWidth
import page.chek.app.shared.readableWidth
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import page.chek.app.LocalApp
import page.chek.app.nav.LocalRouter
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.progress
import page.chek.app.ui.components.ChekLargeTopBar
import page.chek.app.ui.components.Cover
import page.chek.app.ui.components.CoverShape
import page.chek.app.ui.components.EmptyState
import androidx.compose.ui.draw.clip
import java.util.Date

/** The books and comics on this device. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LibraryScreen() {
    val app = LocalApp.current
    val router = LocalRouter.current
    val library = app.library
    val books by library.books.collectAsStateWithLifecycle()
    val positions by app.progress.positions.collectAsStateWithLifecycle()
    val imports by library.imports.collectAsStateWithLifecycle()
    val options by library.options.collectAsStateWithLifecycle()
    val pick = rememberBookPicker()

    // Home's "Add books" and other screens ask through the router.
    LaunchedEffect(router.isImportingFiles) {
        if (router.isImportingFiles) {
            router.isImportingFiles = false
            pick()
        }
    }

    val shown = remember(books, positions, options) { arrange(books, positions, options) }
    val context = LocalContext.current
    var menuBook by remember { mutableStateOf<String?>(null) }
    var bookToRemove by remember { mutableStateOf<Book?>(null) }
    var details by remember { mutableStateOf<Book?>(null) }
    // The books chosen while selecting, null when not.
    var selection by remember { mutableStateOf<Set<String>?>(null) }
    var confirmingBulkRemoval by remember { mutableStateOf(false) }
    BackHandler(enabled = selection != null) { selection = null }
    val toggle: (Book) -> Unit = { book ->
        selection = selection?.let { if (book.id in it) it - book.id else it + book.id }
    }

    val scroll = TopAppBarDefaults.pinnedScrollBehavior()
    // The Add Books button shrinks to its icon while you scroll down and grows back when you scroll up, as in Files and Photos.
    var fabExpanded by remember { mutableStateOf(true) }
    val fabScroll = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < -1f) fabExpanded = false else if (available.y > 1f) fabExpanded = true
                return Offset.Zero
            }
        }
    }
    val haptics = LocalHapticFeedback.current
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection).nestedScroll(fabScroll).bookDrop { library.importBooks(it) },
        topBar = {
            Column {
              // The selection bar fades in over the normal one, as Files and Photos switch modes.
              AnimatedContent(selection, contentKey = { it != null }, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "topBar") { chosen ->
                if (chosen != null) {
                    val chosenBooks = shown.filter { it.id in chosen }
                    SelectionBar(
                        count = chosen.size,
                        allSelected = chosen.size == shown.size && shown.isNotEmpty(),
                        onDone = { selection = null },
                        onSelectAll = { selection = if (chosen.size == shown.size) emptySet() else shown.map { it.id }.toSet() },
                        onFinished = { library.markFinished(chosenBooks); selection = null },
                        onUnread = { library.markUnread(chosenBooks); selection = null },
                        onDelete = { if (chosenBooks.isNotEmpty()) confirmingBulkRemoval = true },
                    )
                } else ChekLargeTopBar(options.filter.navigationTitle, scroll) {
                    // Adding books moved to the floating button, Android's place for a screen's main action.
                    if (books.isNotEmpty()) {
                        val grid = options.layout == LibraryLayout.Grid
                        IconButton(onClick = { library.setOptions { it.copy(layout = if (grid) LibraryLayout.List else LibraryLayout.Grid) } }) {
                            Icon(
                                if (grid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = if (grid) "List" else "Grid",
                            )
                        }
                    }
                    OptionsMenu(options, canSelect = books.isNotEmpty(), onSelect = { selection = emptySet() }) { library.setOptions(it) }
                }
              }
                // Files still being copied in, while the books already here stay usable.
                if (imports.isNotEmpty() && shown.isNotEmpty()) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        },
        floatingActionButton = {
            val emptyWelcome = shown.isEmpty() && options.filter == LibraryFilter.All && imports.isEmpty()
            AnimatedVisibility(
                visible = selection == null && !emptyWelcome,
                enter = scaleIn() + fadeIn(),
                exit = scaleOut() + fadeOut(),
            ) {
                ExtendedFloatingActionButton(
                    text = { Text(if (imports.isEmpty()) "Add Books" else if (imports.size == 1) "Adding 1 book…" else "Adding ${imports.size} books…") },
                    icon = {
                        if (imports.isEmpty()) Icon(Icons.Outlined.Add, contentDescription = null)
                        else LoadingIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                    },
                    onClick = pick,
                    expanded = fabExpanded,
                )
            }
        },
    ) { padding ->
        val bookActions: @Composable (Book) -> Unit = { book ->
            BookMenu(
                book = book,
                status = ReadingStatus.of(positions[book.ref.storageKey]),
                expanded = menuBook == book.id,
                onDismiss = { menuBook = null },
                onRead = { router.open(library.readingItem(book)) },
                onFinished = { library.markFinished(listOf(book)) },
                onUnread = { library.markUnread(listOf(book)) },
                onDetails = { details = book },
                onShare = { shareBook(context, book, library.root) },
                onDelete = { bookToRemove = book },
            )
        }
        when {
            shown.isEmpty() && imports.isNotEmpty() -> Column(
                Modifier.fillMaxSize().padding(padding),
                verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ContainedLoadingIndicator()
                Text(
                    if (imports.size == 1) "Adding 1 book…" else "Adding ${imports.size} books…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            shown.isEmpty() -> when (options.filter) {
                LibraryFilter.Finished -> EmptyState("Books you finish appear here.", null, Icons.Outlined.CheckCircle, modifier = Modifier.padding(padding))
                LibraryFilter.Books -> EmptyState("Books you add appear here.", null, Icons.Outlined.AutoStories, modifier = Modifier.padding(padding))
                LibraryFilter.Comics -> EmptyState("Comics you add appear here.", null, Icons.Outlined.AutoStories, modifier = Modifier.padding(padding))
                LibraryFilter.All -> EmptyState(
                    title = "Your Library",
                    message = "Add books and comics from your files. They're stored on this device.",
                    icon = Icons.Outlined.AutoStories,
                    actionLabel = "Add Books",
                    onAction = pick,
                    modifier = Modifier.padding(padding),
                )
            }
            options.layout == LibraryLayout.Grid -> LazyVerticalGrid(
                columns = GridCells.Adaptive(gridCoverMinWidth(Metrics.gridMinCover)),
                contentPadding = PaddingValues(
                    start = padding.calculateStartPadding(LocalLayoutDirection.current) + Metrics.margin,
                    end = padding.calculateEndPadding(LocalLayoutDirection.current) + Metrics.margin,
                    top = padding.calculateTopPadding() + 8.dp,
                    // Room for the floating button, so it never sits over the last row's captions.
                    bottom = padding.calculateBottomPadding() + 96.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(Metrics.coverSpacing),
                verticalArrangement = Arrangement.spacedBy(Metrics.gridRowSpacing),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(shown, key = { it.id }) { book ->
                    val status = ReadingStatus.of(positions[book.ref.storageKey])
                    val chosen = selection
                    Box(Modifier.animateItem()) {
                        PublicationCell(
                            title = book.title,
                            detail = statusDetail(status, book.authors.ifEmpty { null }),
                            onClick = { if (chosen != null) toggle(book) else router.open(library.readingItem(book)) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (chosen != null) toggle(book) else menuBook = book.id
                            },
                            modifier = Modifier.alpha(if (chosen == null || book.id in chosen) 1f else 0.6f),
                        ) {
                            Box(contentAlignment = Alignment.TopEnd) {
                                Cover(book.coverFile(library.root), book.title)
                                if (chosen != null) SelectionMark(book.id in chosen)
                            }
                        }
                        bookActions(book)
                    }
                }
            }
            else -> LazyColumn(
                contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 96.dp),
                modifier = Modifier.readableWidth().fillMaxSize(),
            ) {
                items(shown, key = { it.id }) { book ->
                    val status = ReadingStatus.of(positions[book.ref.storageKey])
                    Box(Modifier.animateItem()) {
                        DeleteSwipe(enabled = selection == null, onDelete = { bookToRemove = book }) {
                        BookRow(
                            book = book,
                            detail = statusDetail(status, book.authors.ifEmpty { null }),
                            root = library.root,
                            onClick = { if (selection != null) toggle(book) else router.open(library.readingItem(book)) },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (selection != null) toggle(book) else menuBook = book.id
                            },
                            trailing = {
                                val chosen = selection
                                if (chosen != null) {
                                    Checkbox(checked = book.id in chosen, onCheckedChange = { toggle(book) })
                                } else {
                                    IconButton(onClick = { menuBook = book.id }) {
                                        Icon(Icons.Outlined.MoreVert, contentDescription = "More for ${book.title}")
                                    }
                                }
                            },
                            selected = selection?.contains(book.id) == true,
                        )
                        }
                        // Anchored at the row's More button, so the menu opens where it was asked for.
                        Box(Modifier.matchParentSize().padding(end = 16.dp), contentAlignment = Alignment.CenterEnd) {
                            Box { bookActions(book) }
                        }
                    }
                }
            }
        }
    }

    bookToRemove?.let { book ->
        AlertDialog(
            onDismissRequest = { bookToRemove = null },
            title = { Text("Delete \u201C${book.title}\u201D?") },
            text = { Text("Its file and reading position are deleted from this device.") },
            confirmButton = {
                TextButton(onClick = { library.remove(listOf(book)); bookToRemove = null }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { bookToRemove = null }) { Text("Cancel") } },
        )
    }
    if (confirmingBulkRemoval) {
        val chosenBooks = books.filter { it.id in (selection ?: emptySet()) }
        AlertDialog(
            onDismissRequest = { confirmingBulkRemoval = false },
            title = { Text(if (chosenBooks.size == 1) "Delete 1 Book?" else "Delete ${chosenBooks.size} Books?") },
            text = { Text("Their files and reading positions are deleted from this device.") },
            confirmButton = {
                TextButton(onClick = {
                    library.remove(chosenBooks)
                    confirmingBulkRemoval = false
                    selection = null
                }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmingBulkRemoval = false }) { Text("Cancel") } },
        )
    }
    details?.let { book -> BookDetailsSheet(book, positions[book.ref.storageKey]) { details = null } }
}

/** The books matching the options, in their order. */
internal fun arrange(books: List<Book>, positions: Map<String, SavedPosition>, options: LibraryOptions): List<Book> {
    // A book's place is looked up by a key built from its id, so it's only
    // looked up where it's needed, and once per book rather than once per
    // comparison: this runs on the main thread over the whole library.
    val filtered = when (options.filter) {
        LibraryFilter.All -> books
        LibraryFilter.Finished -> books.filter { ReadingStatus.of(positions[it.ref.storageKey]) == ReadingStatus.Finished }
        // Books here means anything read as text: EPUB, PDF and plain text.
        LibraryFilter.Books -> books.filter { it.kind != page.chek.app.data.api.PublicationKind.Comic }
        LibraryFilter.Comics -> books.filter { it.kind == page.chek.app.data.api.PublicationKind.Comic }
    }
    val byTitle = compareBy<Book, String>(NaturalOrder) { it.title }
    return when (options.sort) {
        LibrarySort.Recent -> filtered
            .map { (positions[it.ref.storageKey]?.updatedAt ?: it.addedAt) to it }
            .sortedByDescending { it.first }
            .map { it.second }
        LibrarySort.Title -> filtered.sortedWith(byTitle)
        LibrarySort.Author -> filtered.sortedWith(compareBy<Book, String>(NaturalOrder) { it.authors.ifEmpty { "\uFFFF" } }.then(byTitle))
        LibrarySort.Added -> filtered.sortedByDescending { it.addedAt }
    }
}

/** The More menu: what's shown, its order and its layout, as named groups. */
@Composable
private fun OptionsMenu(
    options: LibraryOptions,
    canSelect: Boolean,
    onSelect: () -> Unit,
    onChange: ((LibraryOptions) -> LibraryOptions) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text("Select") },
                leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) },
                enabled = canSelect,
                onClick = { open = false; onSelect() },
            )
            HorizontalDivider()
            MenuHeader("Show")
            LibraryFilter.entries.forEach { f ->
                CheckItem(f.title, options.filter == f) { onChange { it.copy(filter = f) }; open = false }
            }
            HorizontalDivider()
            MenuHeader("Sort By")
            LibrarySort.entries.forEach { s ->
                CheckItem(s.title, options.sort == s) { onChange { it.copy(sort = s) }; open = false }
            }
            HorizontalDivider()
            MenuHeader("View")
            CheckItem("Grid", options.layout == LibraryLayout.Grid) { onChange { it.copy(layout = LibraryLayout.Grid) }; open = false }
            CheckItem("List", options.layout == LibraryLayout.List) { onChange { it.copy(layout = LibraryLayout.List) }; open = false }
        }
    }
}

/** The top bar while selecting: how many, and what can be done to them all at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onDone: () -> Unit,
    onSelectAll: () -> Unit,
    onFinished: () -> Unit,
    onUnread: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    TopAppBar(
        title = { Text(if (count == 0) "Select Items" else "$count Selected") },
        navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.Outlined.Close, contentDescription = "Done") } },
        actions = {
            IconButton(onClick = onDelete, enabled = count > 0) { Icon(Icons.Outlined.Delete, contentDescription = "Delete") }
            Box {
                IconButton(onClick = { open = true }) { Icon(Icons.Outlined.MoreVert, contentDescription = "More") }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(text = { Text(if (allSelected) "Deselect All" else "Select All") }, onClick = { open = false; onSelectAll() })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Mark as Finished") }, enabled = count > 0, onClick = { open = false; onFinished() })
                    DropdownMenuItem(text = { Text("Mark as Unread") }, enabled = count > 0, onClick = { open = false; onUnread() })
                }
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    )
}

/** Whether a cover is chosen, in its top corner, as Photos marks it. */
@Composable
private fun SelectionMark(selected: Boolean) {
    Icon(
        if (selected) Icons.Filled.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
        contentDescription = if (selected) "Selected" else "Not selected",
        tint = if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.White,
        modifier = Modifier.padding(6.dp).size(24.dp)
            .background(if (selected) MaterialTheme.colorScheme.surface else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f), CircleShape),
    )
}

@Composable
private fun MenuHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
    )
}

@Composable
private fun CheckItem(text: String, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(text) },
        onClick = onClick,
        modifier = Modifier.semantics { selected = checked },
        trailingIcon = { if (checked) Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
    )
}

@Composable
private fun BookMenu(
    book: Book,
    status: ReadingStatus,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onRead: () -> Unit,
    onFinished: () -> Unit,
    onUnread: () -> Unit,
    onDetails: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(text = { Text("Read") }, leadingIcon = { Icon(Icons.Outlined.AutoStories, null) }, onClick = { onDismiss(); onRead() })
        if (status != ReadingStatus.Finished) {
            DropdownMenuItem(text = { Text("Mark as Finished") }, leadingIcon = { Icon(Icons.Outlined.CheckCircle, null) }, onClick = { onDismiss(); onFinished() })
        }
        if (status != ReadingStatus.New) {
            DropdownMenuItem(text = { Text("Mark as Unread") }, leadingIcon = { Icon(Icons.Outlined.RadioButtonUnchecked, null) }, onClick = { onDismiss(); onUnread() })
        }
        DropdownMenuItem(text = { Text("Details") }, leadingIcon = { Icon(Icons.Outlined.Info, null) }, onClick = { onDismiss(); onDetails() })
        DropdownMenuItem(text = { Text("Share") }, leadingIcon = { Icon(Icons.Outlined.Share, null) }, onClick = { onDismiss(); onShare() })
        HorizontalDivider()
        DropdownMenuItem(
            text = { Text("Delete…", color = MaterialTheme.colorScheme.error) },
            leadingIcon = { Icon(Icons.Outlined.Delete, null, tint = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

/** A book as a list row: a small cover, its title and one detail. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookRow(
    book: Book,
    detail: String?,
    root: java.io.File,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    selected: Boolean = false,
) {
    // Chosen rows take a tint, as Files does, so a selection reads at a glance and not only by its check box.
    val container by animateColorAsState(
        if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.background,
        label = "row",
    )
    ListItem(
        headlineContent = { Text(book.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        supportingContent = detail?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
        leadingContent = {
            Cover(book.coverFile(root), book.title, Modifier.width(Metrics.rowCoverWidth).clip(CoverShape))
        },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = container),
        modifier = Modifier.combinedClickable(onClick = onClick, onLongClickLabel = "More", onLongClick = onLongClick),
    )
}

/** What's known about a book, in a sheet: the cover first, then the facts as one Android 16 grouped list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookDetailsSheet(book: Book, position: SavedPosition?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val root = LocalApp.current.library.root
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Cover(book.coverFile(root), book.title, Modifier.width(112.dp).clip(MaterialTheme.shapes.medium))
            Text(
                book.title,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 16.dp),
            )
            book.authors.ifEmpty { null }?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            }
            val rows = buildList {
                book.seriesTitle?.let { series ->
                    val number = book.seriesPosition?.let { p -> if (p % 1.0 == 0.0) " ${p.toLong()}" else " $p" } ?: ""
                    add("Series" to series + number)
                }
                add("Format" to formatName(book.format))
                add("Size" to Formatter.formatShortFileSize(context, book.fileSize))
                add("Added" to DateFormat.getMediumDateFormat(context).format(Date(book.addedAt)))
                add("Progress" to (statusDetail(ReadingStatus.of(position), null) ?: "Not started"))
            }
            Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                rows.forEachIndexed { index, (label, value) ->
                    Detail(label, value, groupShape(index, rows.size))
                }
            }
        }
    }
}

/** Big corners on the group's outside, small ones between rows, as Android 16's Settings draws a group. */
@Composable
private fun groupShape(index: Int, count: Int): RoundedCornerShape {
    val big = 20.dp
    val small = 4.dp
    return RoundedCornerShape(
        topStart = if (index == 0) big else small,
        topEnd = if (index == 0) big else small,
        bottomStart = if (index == count - 1) big else small,
        bottomEnd = if (index == count - 1) big else small,
    )
}

@Composable
private fun Detail(label: String, value: String, shape: RoundedCornerShape) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Text(value, style = MaterialTheme.typography.bodyMedium) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        modifier = Modifier.clip(shape),
    )
}

fun formatName(format: String): String = when (format) {
    "epub" -> "EPUB"
    "pdf" -> "PDF"
    "cbz" -> "CBZ"
    "cbt" -> "CBT"
    "txt" -> "Text"
    "md" -> "Markdown"
    else -> format.uppercase()
}

/**
 * A swipe toward the start that asks to delete, then springs back, so
 * the row stays until you've confirmed and the list never disagrees with
 * the books it shows.
 */
@Composable
private fun DeleteSwipe(enabled: Boolean, onDelete: () -> Unit, content: @Composable () -> Unit) {
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        gesturesEnabled = enabled,
        onDismiss = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) onDelete()
            scope.launch { state.reset() }
        },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 24.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Icon(Icons.Outlined.Delete, contentDescription = "Delete", tint = MaterialTheme.colorScheme.onErrorContainer)
            }
        },
    ) {
        Box(Modifier.background(MaterialTheme.colorScheme.background)) { content() }
    }
}
