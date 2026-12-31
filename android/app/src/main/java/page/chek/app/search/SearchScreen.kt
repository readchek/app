package page.chek.app.search

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import page.chek.app.data.api.SourceSeriesItem
import page.chek.app.sources.SeriesCell
import page.chek.app.ui.components.SampleLibraryLabel
import page.chek.app.ui.components.isSampleLibraryOpen
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material3.AppBarWithSearch
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import page.chek.app.shared.GroupedItem
import page.chek.app.ui.components.ShapedIcon
import page.chek.app.shared.groupedListItemColors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.launch
import page.chek.app.LocalApp
import page.chek.app.data.api.ChekApi
import page.chek.app.data.api.ChekError
import page.chek.app.nav.LocalRouter
import page.chek.app.nav.Routes
import page.chek.app.shared.PublicationShelf
import page.chek.app.shared.bottomOnly
import page.chek.app.shared.readableWidth
import page.chek.app.shared.withoutBottom
import page.chek.app.library.Book
import page.chek.app.library.PublicationCell
import page.chek.app.library.library
import page.chek.app.library.statusDetail
import page.chek.app.reader.ReadingStatus
import page.chek.app.reader.SavedPosition
import page.chek.app.reader.progress
import page.chek.app.ui.components.Cover
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.remember
import page.chek.app.shared.SectionHeader
import page.chek.app.shared.openServerPublication
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.LoadState
import androidx.activity.compose.BackHandler
import page.chek.app.ui.theme.choiceButtonColors

/** Looks through the library on this device and every shared library at once. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchScreen() {
    val app = LocalApp.current
    val model = viewModel { SearchModel(app) }
    val recents = app.recentSearches
    val recentItems by recents.items.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    // Where the search field starts, so the sample's label lines up with it on phones and tablets alike.
    var fieldX by remember { mutableStateOf(0f) }
    var barX by remember { mutableStateOf(0f) }
    val density = LocalDensity.current
    val searchBarState = rememberSearchBarState()
    // The bar slides away as results scroll up and comes back on the way down, as in Pixel apps.
    val scrollBehavior = SearchBarDefaults.enterAlwaysSearchBarScrollBehavior()
    // Back clears a search before it leaves the tab, as Pixel apps close theirs.
    BackHandler(enabled = model.query.isNotEmpty()) {
        model.update("")
        focus.clearFocus()
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column(Modifier.onGloballyPositioned { barX = it.positionInRoot().x }) {
                AppBarWithSearch(
                    state = searchBarState,
                    inputField = {
                        // Never expands into a full-screen bar: recents and
                        // results show in the screen itself, so opening one
                        // never leaves a search dialog over the reader.
                        SearchBarDefaults.InputField(
                            modifier = Modifier.onGloballyPositioned { fieldX = it.positionInRoot().x },
                            query = model.query,
                            onQueryChange = model::update,
                            onSearch = {
                                recents.add(it)
                                focus.clearFocus()
                            },
                            expanded = false,
                            onExpandedChange = {},
                            placeholder = { Text(searchPrompt(model), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = if (model.query.isNotEmpty()) ({
                                IconButton(onClick = { model.update("") }) { Icon(Icons.Outlined.Clear, "Clear") }
                            }) else null,
                        )
                    },
                    actions = { ScopeButton(model) },
                    scrollBehavior = scrollBehavior,
                    colors = SearchBarDefaults.appBarWithSearchColors(appBarContainerColor = MaterialTheme.colorScheme.background),
                )
                // The search field is this tab's title, so the sample's label sits
                // under it, lined up with the field's text, as the other tabs' subtitles.
                AnimatedVisibility(isSampleLibraryOpen(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    SampleLibraryLabel(Modifier.fillMaxWidth().padding(start = with(density) { (fieldX - barX).coerceAtLeast(0f).toDp() } + 16.dp, end = 16.dp, top = 2.dp, bottom = 8.dp))
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.padding(padding.withoutBottom()).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            if (model.query.isBlank()) {
                RecentSearchesList(recentItems, padding.bottomOnly(), onSearch = model::update, onRemove = recents::remove, onClear = recents::clear)
            } else {
                Results(model, padding.bottomOnly(24.dp), onOpened = { recents.add(model.query) })
            }
        }
    }
}

@Composable
private fun RecentSearchesList(items: List<String>, contentPadding: PaddingValues, onSearch: (String) -> Unit, onRemove: (String) -> Unit, onClear: () -> Unit) {
    if (items.isEmpty()) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ShapedIcon(Icons.Outlined.Search, Modifier.padding(bottom = 8.dp))
            Text("Search", style = MaterialTheme.typography.titleLarge)
            Text(
                "Find books, comics, and authors in your library and your shared libraries.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 400.dp),
            )
        }
        return
    }
    LazyColumn(Modifier.readableWidth().fillMaxSize(), contentPadding = contentPadding) {
        item("header") {
            SectionHeader("Recent") { TextButton(onClick = onClear) { Text("Clear") } }
        }
        itemsIndexed(items, key = { _, it -> it }) { index, query ->
            GroupedItem(index, items.size, Modifier.animateItem()) {
                ListItem(
                    modifier = Modifier.clickable { onSearch(query) },
                    leadingContent = { Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    headlineContent = { Text(query) },
                    trailingContent = {
                        IconButton(onClick = { onRemove(query) }) { Icon(Icons.Outlined.Close, "Remove") }
                    },
                    colors = groupedListItemColors(),
                )
            }
        }
    }
}

/** A shelf for each library that found something, added as each answers. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Results(model: SearchModel, contentPadding: PaddingValues, onOpened: () -> Unit) {
    val app = LocalApp.current
    val books by app.library.books.collectAsStateWithLifecycle()
    val positions by app.progress.positions.collectAsStateWithLifecycle()
    val scopeChoice = model.scope
    val local = remember(books, model.query, model.filter, scopeChoice) {
        if (scopeChoice == SearchScope.Everywhere || scopeChoice == SearchScope.Library) matching(books, model.query, model.filter) else emptyList()
    }
    val router = LocalRouter.current
    val scope = rememberCoroutineScope()
    val results = model.results.filter { scopeChoice == SearchScope.Everywhere || scopeChoice == SearchScope.Server(it.accountId) }
    val found = results.mapNotNull { r ->
        (r.state as? LoadState.Loaded)?.value?.filter { model.filter.matches(it.kind) }?.takeIf { it.isNotEmpty() }?.let { r to it }
    }
    val sites = model.sites.filter {
        it.matches(model.filter) && (scopeChoice == SearchScope.Everywhere || scopeChoice == SearchScope.Site(it.accountId, it.source.id))
    }
    val foundSites = sites.mapNotNull { site -> (site.state as? LoadState.Loaded)?.value?.takeIf { it.isNotEmpty() }?.let { site to it } }
    val searching = results.filter { it.state is LoadState.Loading }
    val searchingSites = sites.filter { it.state is LoadState.Loading }
    val failures = results.filter { it.state is LoadState.Failed }
    val siteFailures = sites.filter { it.state is LoadState.Failed }
    val searchingNames = searching.map { it.name } + searchingSites.map { it.source.name }

    LazyColumn(Modifier.readableWidth().fillMaxSize(), contentPadding = contentPadding) {
        item("filters") {
            // One choice of three, as a connected button group.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
            ) {
                val kinds = KindFilter.entries
                kinds.forEachIndexed { index, kind ->
                    ToggleButton(
                        checked = model.filter == kind,
                        onCheckedChange = { model.filter = kind },
                        colors = choiceButtonColors(),
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            kinds.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        // The filled shape already marks the choice; a check mark only squeezed
                        // "Books and Comics" into an ellipsis on a phone.
                        modifier = Modifier.weight(1f).semantics { role = Role.RadioButton; contentDescription = kind.label },
                    ) {
                        Text(kind.shortLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        // Your own books first, as on iOS: they open at once and never fail.
        if (local.isNotEmpty()) {
            item("library") {
                LibraryShelf(local, positions) { book ->
                    onOpened()
                    router.open(app.library.readingItem(book))
                }
            }
        }
        if (model.results.isEmpty() && local.isEmpty() && scopeChoice == SearchScope.Everywhere) {
            item("no-servers") {
                EmptyState(
                    title = "No Shared Libraries",
                    message = "Add a shared library to search its books and comics.",
                    actionLabel = "Add Shared Library",
                    onAction = { router.push(Routes.AddServer) },
                    modifier = Modifier.padding(top = 56.dp),
                )
            }
        }
        found.forEach { (place, items) ->
            item("server-${place.accountId}") {
                ServerShelf(place, items) { pub ->
                    onOpened()
                    scope.launch { app.openServerPublication(router, place.accountId, pub) }
                }
            }
        }
        foundSites.forEach { (site, items) ->
            item("site-${site.id}") {
                SiteShelf(site, items, onHeader = { router.push(Routes.Source(site.accountId, site.source.id, site.source.name)) }) { series ->
                    onOpened()
                    router.push(Routes.SourceSeries(site.accountId, site.source.id, series.id, series.title))
                }
            }
        }
        if (searchingNames.isNotEmpty()) {
            item("searching") {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LoadingIndicator(Modifier.size(32.dp))
                    Text(
                        "Searching ${listNames(searchingNames)}…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        items(failures, key = { "failed-${it.accountId}" }) { place ->
            val error = (place.state as LoadState.Failed).error
            ListItem(
                leadingContent = { Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                headlineContent = { Text("Couldn't search ${place.name}") },
                supportingContent = { Text((error as? ChekError)?.title ?: "Couldn't Load Content") },
                trailingContent = { TextButton(onClick = { model.retry(place.accountId) }) { Text("Try Again") } },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            )
        }
        items(siteFailures, key = { "failed-site-${it.id}" }) { site ->
            val error = (site.state as LoadState.Failed).error
            ListItem(
                leadingContent = { Icon(Icons.Outlined.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                headlineContent = { Text("Couldn't search ${site.source.name}") },
                supportingContent = { Text((error as? ChekError)?.title ?: "Couldn't Load Content") },
                trailingContent = { TextButton(onClick = { model.retrySite(site.id) }) { Text("Try Again") } },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            )
        }
        if ((model.results.isNotEmpty() || scopeChoice == SearchScope.Library) && local.isEmpty() && found.isEmpty() && foundSites.isEmpty() &&
            searchingNames.isEmpty() && failures.isEmpty() && siteFailures.isEmpty()
        ) {
            item("nothing") {
                EmptyState(
                    title = "No Results",
                    message = "Nothing matches “${model.query.trim()}”.",
                    icon = Icons.Outlined.Search,
                    modifier = Modifier.padding(top = 56.dp),
                )
            }
        }
    }
}

@Composable
private fun ServerShelf(place: ServerResults, items: List<ChekApi.PublicationSummary>, onOpen: (ChekApi.PublicationSummary) -> Unit) {
    val app = LocalApp.current
    PublicationShelf(
        title = place.name,
        accountId = place.accountId,
        client = app.servers.client(place.accountId),
        items = items,
        onOpen = onOpen,
    )
}

/** The search field's prompt, naming the one place searched when there's one. */
@Composable
private fun searchPrompt(model: SearchModel): String {
    val app = LocalApp.current
    return when (val scope = model.scope) {
        SearchScope.Everywhere -> "Books, Comics, and Authors"
        SearchScope.Library -> "Search Your Library"
        is SearchScope.Server -> "Search ${app.servers.accounts.value.firstOrNull { it.id == scope.accountId }?.name.orEmpty()}"
        is SearchScope.Site -> "Search ${model.sites.firstOrNull { it.accountId == scope.accountId && it.source.id == scope.sourceId }?.source?.name.orEmpty()}"
    }
}

/** Where to search, as the search bar's action that opens the places to choose from. */
@Composable
private fun ScopeButton(model: SearchModel) {
    val app = LocalApp.current
    val accounts by app.servers.accounts.collectAsStateWithLifecycle()
    val signedIn = accounts.filter { app.servers.isSignedIn(it.id) }
    var open by remember { mutableStateOf(false) }
    val sites = model.sites.filter { it.matches(model.filter) }
    val label = when (val scope = model.scope) {
        SearchScope.Everywhere -> "Everywhere"
        SearchScope.Library -> "Library"
        is SearchScope.Server -> accounts.firstOrNull { it.id == scope.accountId }?.name ?: "Library"
        is SearchScope.Site -> model.sites.firstOrNull { it.accountId == scope.accountId && it.source.id == scope.sourceId }?.source?.name ?: "Site"
    }
    Box {
        IconToggleButton(checked = model.scope != SearchScope.Everywhere, onCheckedChange = { open = true }) {
            Icon(Icons.Outlined.FilterList, contentDescription = "Search In: $label")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val choose: (SearchScope) -> Unit = { model.scope = it; open = false }
            // The current choice carries a check, as Android menus mark one.
            val check: (SearchScope) -> (@Composable () -> Unit)? = { s -> if (model.scope == s) ({ Icon(Icons.Outlined.Check, null) }) else null }
            DropdownMenuItem(text = { Text("Everywhere") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, trailingIcon = check(SearchScope.Everywhere), onClick = { choose(SearchScope.Everywhere) })
            DropdownMenuItem(text = { Text("Library") }, leadingIcon = { Icon(Icons.Outlined.LibraryBooks, null) }, trailingIcon = check(SearchScope.Library), onClick = { choose(SearchScope.Library) })
            signedIn.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.name) },
                    leadingIcon = { Icon(Icons.Outlined.AccountBalance, null) },
                    trailingIcon = check(SearchScope.Server(account.id)),
                    onClick = { choose(SearchScope.Server(account.id)) },
                )
            }
            // Only sites that have what's chosen to show, each naming its library when there's more than one.
            sites.forEach { site ->
                DropdownMenuItem(
                    text = {
                        Text(if (signedIn.size > 1) "${site.source.name} · ${accounts.firstOrNull { it.id == site.accountId }?.name.orEmpty()}" else site.source.name)
                    },
                    leadingIcon = { Icon(Icons.Outlined.Public, null) },
                    trailingIcon = check(SearchScope.Site(site.accountId, site.source.id)),
                    onClick = { choose(SearchScope.Site(site.accountId, site.source.id)) },
                )
            }
        }
    }
}

/** What one site found, headed by its name leading to everything it has. */
@Composable
private fun SiteShelf(site: SiteResults, items: List<SourceSeriesItem>, onHeader: () -> Unit, onOpen: (SourceSeriesItem) -> Unit) {
    val app = LocalApp.current
    val client = remember(site.accountId) { app.servers.client(site.accountId) }
    Column {
        SectionHeader(site.source.name, modifier = Modifier.clickable(onClick = onHeader))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(items, key = { it.id }) { series ->
                SeriesCell(series, client, Modifier.width(112.dp).clickable { onOpen(series) })
            }
        }
    }
}

/** Books on this device whose title, author or series has every word typed. */
internal fun matching(books: List<Book>, query: String, filter: KindFilter): List<Book> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return books.filter { book ->
        filter.matches(book.kind) && words.all { word ->
            book.title.contains(word, ignoreCase = true) ||
                book.authors.contains(word, ignoreCase = true) ||
                book.seriesTitle?.contains(word, ignoreCase = true) == true
        }
    }
        // Each title is lowercased once, not once per comparison: one letter can match most of a large library.
        .map { it.title.lowercase() to it }
        .sortedBy { it.first }
        .take(50)
        .map { it.second }
}

@Composable
private fun LibraryShelf(books: List<Book>, positions: Map<String, SavedPosition>, onOpen: (Book) -> Unit) {
    val app = LocalApp.current
    Column {
        SectionHeader("Library")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(books, key = { it.id }) { book ->
                val status = ReadingStatus.of(positions[book.ref.storageKey])
                PublicationCell(
                    title = book.title,
                    detail = statusDetail(status, book.authors.ifEmpty { null }, false),
                    onClick = { onOpen(book) },
                    modifier = Modifier.width(112.dp),
                ) {
                    Cover(book.coverFile(app.library.root), book.title)
                }
            }
        }
    }
}

private fun listNames(names: List<String>): String = when (names.size) {
    0 -> ""
    1 -> names[0]
    2 -> "${names[0]} and ${names[1]}"
    else -> names.dropLast(1).joinToString(", ") + ", and " + names.last()
}
