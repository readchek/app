package page.chek.app.search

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
import page.chek.app.shared.DemoBanner
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import page.chek.app.ui.components.ChekLargeTopBar
import page.chek.app.ui.components.EmptyState
import page.chek.app.ui.components.LoadState

/** Looks through the library on this device and every shared library at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen() {
    val app = LocalApp.current
    val model = viewModel { SearchModel(app) }
    val recents = app.recentSearches
    val recentItems by recents.items.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            Column {
                ChekLargeTopBar("Search", scrollBehavior)
                DemoBanner()
                SearchBar(
                    inputField = {
                        SearchBarDefaults.InputField(
                            query = model.query,
                            onQueryChange = model::update,
                            onSearch = {
                                recents.add(it)
                                focus.clearFocus()
                            },
                            expanded = false,
                            onExpandedChange = {},
                            placeholder = { Text(searchPrompt(model)) },
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = if (model.query.isNotEmpty()) ({
                                IconButton(onClick = { model.update("") }) { Icon(Icons.Outlined.Clear, "Clear") }
                            }) else null,
                        )
                    },
                    expanded = false,
                    onExpandedChange = {},
                    modifier = Modifier.readableWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp).fillMaxWidth(),
                ) {}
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
        EmptyState(
            title = "Search",
            message = "Find books, comics, and authors in your library and your shared libraries.",
            icon = Icons.Outlined.Search,
        )
        return
    }
    LazyColumn(Modifier.readableWidth().fillMaxSize(), contentPadding = contentPadding) {
        item("header") {
            SectionHeader("Recent") { TextButton(onClick = onClear) { Text("Clear") } }
        }
        items(items, key = { it }) { query ->
            ListItem(
                modifier = Modifier.clickable { onSearch(query) },
                leadingContent = { Icon(Icons.Outlined.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                headlineContent = { Text(query) },
                trailingContent = {
                    IconButton(onClick = { onRemove(query) }) { Icon(Icons.Outlined.Close, "Remove") }
                },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.background),
            )
        }
    }
}

/** A shelf for each library that found something, added as each answers. */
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
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ScopeChip(model)
                KindFilter.entries.forEach { kind ->
                    FilterChip(
                        selected = model.filter == kind,
                        onClick = { model.filter = kind },
                        label = { Text(kind.label) },
                    )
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
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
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

/** Where to search, as a chip that opens the places to choose from. */
@Composable
private fun ScopeChip(model: SearchModel) {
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
        FilterChip(
            selected = model.scope != SearchScope.Everywhere,
            onClick = { open = true },
            label = { Text(label) },
            trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, null, Modifier.size(18.dp)) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val choose: (SearchScope) -> Unit = { model.scope = it; open = false }
            DropdownMenuItem(text = { Text("Everywhere") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, onClick = { choose(SearchScope.Everywhere) })
            DropdownMenuItem(text = { Text("Library") }, leadingIcon = { Icon(Icons.Outlined.LibraryBooks, null) }, onClick = { choose(SearchScope.Library) })
            signedIn.forEach { account ->
                DropdownMenuItem(
                    text = { Text(account.name) },
                    leadingIcon = { Icon(Icons.Outlined.AccountBalance, null) },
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
private fun matching(books: List<Book>, query: String, filter: KindFilter): List<Book> {
    val words = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return emptyList()
    return books.filter { book ->
        filter.matches(book.kind) && words.all { word ->
            book.title.contains(word, ignoreCase = true) ||
                book.authors.contains(word, ignoreCase = true) ||
                book.seriesTitle?.contains(word, ignoreCase = true) == true
        }
    }.sortedBy { it.title.lowercase() }.take(50)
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
