package page.chek.app.sources

import androidx.compose.runtime.Composable
import page.chek.app.nav.Routes
import page.chek.app.ui.components.Placeholder

@Composable fun SourceScreen(route: Routes.Source) = Placeholder(route.name)
@Composable fun SourceSeriesScreen(route: Routes.SourceSeries) = Placeholder(route.title)
@Composable fun ExtensionsScreen(route: Routes.Extensions) = Placeholder("Sites")
@Composable fun UpdatesScreen() = Placeholder("Updates")
