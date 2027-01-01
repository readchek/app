import { render } from "solid-js/web"
import {
  Outlet,
  RouterProvider,
  createRootRoute,
  createRoute,
  createRouter,
  lazyRouteComponent,
  redirect,
} from "@tanstack/solid-router"
import { Page } from "./components/Page.tsx"
import { buttonVariants } from "./components/ui/button.tsx"
import { ContentSettings } from "./routes/ContentSettings.tsx"
import { AppShell } from "./app/AppShell.tsx"
import { Home } from "./app/Home.tsx"
import { ScreenError } from "./app/ScreenError.tsx"
import { ScreenFocus } from "./app/ScreenFocus.tsx"
import { AccountSettings } from "./app/settings/AccountSettings.tsx"
import { Settings as AppSettings } from "./app/settings/Settings.tsx"
import { AddServer } from "./app/SignIn.tsx"
import { Search } from "./app/Search.tsx"
import { Book } from "./app/shared/Book.tsx"
import { Library } from "./app/shared/Library.tsx"
import { Series } from "./app/shared/Series.tsx"
import { Shared } from "./app/shared/Shared.tsx"
import { Following } from "./app/sites/Following.tsx"
import { ManageSites } from "./app/sites/ManageSites.tsx"
import { Site } from "./app/sites/Site.tsx"
import { SiteSeries } from "./app/sites/SiteSeries.tsx"
import { Sites } from "./app/sites/Sites.tsx"
import "./styles.css"

// The readers and the admin panel load when first opened, so the screens
// most visits start on don't wait for their code.
const Reader = lazyRouteComponent(() => import("./app/reader/Reader.tsx"), "Reader")
const SiteReader = lazyRouteComponent(() => import("./app/reader/SiteReader.tsx"), "SiteReader")
const AdminShell = lazyRouteComponent(() => import("./admin/AdminShell.tsx"), "AdminShell")
const Libraries = lazyRouteComponent(() => import("./admin/Libraries.tsx"), "Libraries")
const AddLibrary = lazyRouteComponent(() => import("./admin/AddLibrary.tsx"), "AddLibrary")
const LibraryDetail = lazyRouteComponent(() => import("./admin/LibraryDetail.tsx"), "LibraryDetail")
const Users = lazyRouteComponent(() => import("./admin/Users.tsx"), "Users")
const NewUser = lazyRouteComponent(() => import("./admin/UserForm.tsx"), "NewUser")
const EditUser = lazyRouteComponent(() => import("./admin/UserForm.tsx"), "EditUser")
const Extensions = lazyRouteComponent(() => import("./admin/Extensions.tsx"), "Extensions")
const Settings = lazyRouteComponent(() => import("./admin/Settings.tsx"), "Settings")

/** One value of an address's query, left out when it's missing or empty. */
const textOf = <K extends string>(search: Record<string, unknown>, key: K) => {
  const value = search[key]
  return (typeof value === "string" && value ? { [key]: value } : {}) as Partial<Record<K, string>>
}

const root = createRootRoute({
  component: () => (
    <>
      <Outlet />
      <ScreenFocus />
    </>
  ),
  notFoundComponent: () => (
    <Page title="Page not found" lead="There's nothing at this address.">
      <a href="/" class={buttonVariants()}>
        Go to Reading Now
      </a>
    </Page>
  ),
})

// The reading app: every screen inside the shell, which welcomes people
// who haven't signed in to a server yet.
const app = createRoute({ getParentRoute: () => root, id: "app", component: AppShell })

const home = createRoute({ getParentRoute: () => app, path: "/", component: Home })

const shared = createRoute({ getParentRoute: () => app, path: "/shared", component: Shared })

const library = createRoute({
  getParentRoute: () => app,
  path: "/shared/$server/libraries/$libraryId",
  // By title from the first one when neither is there.
  validateSearch: (search: Record<string, unknown>): { sort?: "added" | "read"; from?: string } =>
    search.sort === "added" || search.sort === "read"
      ? { sort: search.sort }
      : textOf({ from: search.from === undefined ? "" : String(search.from) }, "from"),
  component: Library,
})

const series = createRoute({
  getParentRoute: () => app,
  path: "/shared/$server/series/$seriesId",
  component: Series,
})

const book = createRoute({
  getParentRoute: () => app,
  path: "/shared/$server/books/$publicationId",
  component: Book,
})

const following = createRoute({
  getParentRoute: () => app,
  path: "/following",
  component: Following,
})

const sites = createRoute({ getParentRoute: () => app, path: "/sites", component: Sites })

// `server` is the account's key, as everywhere; `$extensionId` the
// extension's reverse-DNS id. Site series ids are the site's own and can
// hold anything, so they go in the query.
const manageSites = createRoute({
  getParentRoute: () => app,
  path: "/sites/$server/manage",
  component: ManageSites,
})

const site = createRoute({
  getParentRoute: () => app,
  path: "/sites/$server/$extensionId",
  validateSearch: (search: Record<string, unknown>): { q?: string } => textOf(search, "q"),
  component: Site,
})

const siteSeries = createRoute({
  getParentRoute: () => app,
  path: "/sites/$server/$extensionId/series",
  validateSearch: (search: Record<string, unknown>): { id: string } => ({
    id: typeof search.id === "string" ? search.id : String(search.id ?? ""),
  }),
  component: SiteSeries,
})

const searchRoute = createRoute({
  getParentRoute: () => app,
  path: "/search",
  validateSearch: (search: Record<string, unknown>): { q?: string } => textOf(search, "q"),
  component: Search,
})

const settings = createRoute({
  getParentRoute: () => app,
  path: "/settings",
  component: AppSettings,
})

const accountSettings = createRoute({
  getParentRoute: () => app,
  path: "/settings/$server",
  component: AccountSettings,
})

// `server` fills in the address, such as when a session ended. The iOS
// app's link also carries a one-time sign-in code in the fragment.
const signInRoute = createRoute({
  getParentRoute: () => app,
  path: "/sign-in",
  validateSearch: (search: Record<string, unknown>): { server?: string } =>
    textOf(search, "server"),
  component: AddServer,
})

// A publication open full screen, outside the shell. `server` is the
// account's host, as accountKey makes it.
const read = createRoute({
  getParentRoute: () => root,
  path: "/read/$server/$publicationId",
  component: Reader,
})

// A chapter read straight from a site. The link brings the chapter's
// title, since the server can't be asked for one chapter alone.
const chapter = createRoute({
  getParentRoute: () => root,
  path: "/chapter/$server/$extensionId",
  validateSearch: (
    search: Record<string, unknown>,
  ): { series: string; chapter: string; title?: string } => ({
    series: String(search.series ?? ""),
    chapter: String(search.chapter ?? ""),
    ...textOf(search, "title"),
  }),
  component: SiteReader,
})

export const contentSettings = createRoute({
  getParentRoute: () => root,
  path: "/settings/content",
  // `server` is the Chek server the app opened this page for. The app puts
  // its one-time sign-in code in the fragment, which browsers never send.
  validateSearch: (search: Record<string, unknown>): { server?: string } =>
    textOf(search, "server"),
  component: ContentSettings,
})

// The admin panel. The Chek server serves the same screens at its own
// address, built with `bun run build:server`.
const admin = createRoute({
  getParentRoute: () => root,
  path: "/admin",
  // `server` is the Chek server to manage, filled in for the visitor.
  validateSearch: (search: Record<string, unknown>): { server?: string } =>
    textOf(search, "server"),
  component: AdminShell,
})

const adminHome = createRoute({
  getParentRoute: () => admin,
  path: "/",
  beforeLoad: () => {
    // The hash can hold a new server's setup token.
    throw redirect({ to: "/admin/libraries", replace: true, hash: true })
  },
})

const adminLibraries = createRoute({
  getParentRoute: () => admin,
  path: "/libraries",
  component: Libraries,
})

const adminAddLibrary = createRoute({
  getParentRoute: () => admin,
  path: "/libraries/new",
  // `welcome` when the admin was just made, as the second step of setup.
  validateSearch: (search: Record<string, unknown>): { welcome?: boolean } =>
    search.welcome === true || search.welcome === "true" ? { welcome: true } : {},
  component: AddLibrary,
})

const adminLibrary = createRoute({
  getParentRoute: () => admin,
  path: "/libraries/$libraryId",
  component: LibraryDetail,
})

const adminUsers = createRoute({ getParentRoute: () => admin, path: "/users", component: Users })

const adminNewUser = createRoute({
  getParentRoute: () => admin,
  path: "/users/new",
  component: NewUser,
})

const adminUser = createRoute({
  getParentRoute: () => admin,
  path: "/users/$userId",
  component: EditUser,
})

const adminExtensions = createRoute({
  getParentRoute: () => admin,
  path: "/extensions",
  component: Extensions,
})

const adminSettings = createRoute({
  getParentRoute: () => admin,
  path: "/settings",
  component: Settings,
})

const router = createRouter({
  // A link's code starts loading when it's hovered or touched, so a reader
  // loaded on first use is usually ready by the click.
  defaultPreload: "intent",
  defaultErrorComponent: ScreenError,
  // Back returns to where the page was scrolled, as it does on any website.
  scrollRestoration: true,
  routeTree: root.addChildren([
    app.addChildren([
      home,
      following,
      shared,
      library,
      series,
      book,
      sites,
      manageSites,
      site,
      siteSeries,
      searchRoute,
      settings,
      accountSettings,
      signInRoute,
    ]),
    read,
    chapter,
    contentSettings,
    admin.addChildren([
      adminHome,
      adminLibraries,
      adminAddLibrary,
      adminLibrary,
      adminUsers,
      adminNewUser,
      adminUser,
      adminExtensions,
      adminSettings,
    ]),
  ]),
})

declare module "@tanstack/solid-router" {
  interface Register {
    router: typeof router
  }
}

declare global {
  interface Window {
    /** Set by public/recover.js. */
    chekRecover?: () => boolean
  }
}

// The demo build answers the API itself, so that starts before any screen asks.
const ready =
  import.meta.env.MODE === "demo"
    ? import("./demo/open.ts").then((demo) => demo.openDemo())
    : Promise.resolve()

void ready.then(() =>
  render(() => <RouterProvider router={router} />, document.getElementById("root")!),
)

// A tab left open across a release asks for screens' code by the old
// release's names, which no longer exist. Loading the page again picks up
// the new release (public/recover.js). A link that was only hovered waits
// until something is opened, so nobody loses what they were doing.
let outdated = false
addEventListener("vite:preloadError", () => {
  const opening = router.state.status === "pending" || !router.state.resolvedLocation
  const reading = /^\/(read|chapter)\//.test(location.pathname)
  if (opening || reading) window.chekRecover?.()
  else if (navigator.onLine) outdated = true
})
router.subscribe("onBeforeLoad", ({ pathChanged }) => {
  if (outdated && pathChanged) window.chekRecover?.()
})

// Installed, the app opens without a connection. Only built apps register
// it, so development always loads fresh files.
if (import.meta.env.PROD && "serviceWorker" in navigator) {
  void navigator.serviceWorker.register(`${import.meta.env.BASE_URL}sw.js`).catch(() => {})
}
