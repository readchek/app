package page.chek.app.shared

import androidx.compose.runtime.Composable
import page.chek.app.nav.Routes
import page.chek.app.ui.components.Placeholder

@Composable fun SharedScreen() = Placeholder("Shared")
@Composable fun AddServerScreen() = Placeholder("Add Shared Library")
@Composable fun SignInScreen(route: Routes.SignIn) = Placeholder("Sign In")
@Composable fun ServerHomeScreen(route: Routes.Server) = Placeholder("Server")
@Composable fun ServerLibraryScreen(route: Routes.ServerLibrary) = Placeholder(route.name)
@Composable fun SeriesScreen(route: Routes.Series) = Placeholder(route.title)
