# AGENTS.md

Guidance for anyone changing this repository, human or agent. Read it before writing code.

## What this is

The native Chek apps for iPhone, iPad and Android. Chek is a reader for books and comics wherever they are kept: local files first, then libraries served by Chek's own server, which also reads Komga and Kavita libraries. The apps don't connect to Komga or Kavita directly. Product direction lives in [readchek/chek's docs/product.md](https://github.com/readchek/chek/blob/main/docs/product.md).

## Decisions already made

- **Reading goes through Chek Reader.** Opening, laying out and paging publications belong to [readchek/chek-reader](https://github.com/readchek/chek-reader). When the app needs something the reader can't do, change the package rather than working around it here, since other apps use it too.
- **Local reading needs no account or server.** Server sources are added alongside the on-device library, not in place of it.
- **App identity.** Chek replaces Chibi Manga on the App Store, so it keeps Chibi Manga's bundle id `run.chibi.manga` and team `KZX5HZ32P9`, and its version and build stay above Chibi Manga's last builds (1.6, build 13); every new build number is higher than the last one in the Xcode project. Chek's SwiftData store is named `Chek` so it never opens the default store Chibi Manga left on updated devices. The books Chibi Manga imported (`Documents/imports`, listed in `.library.json`) move into Chek's library on first launch, keeping each one's page.
- **Platforms.** Build with Xcode 27 and Swift 6.4, and deploy to iOS and iPadOS 26 or later. Put 27-only APIs behind `if #available`.
- **SwiftUI and SwiftData.** Books are `Book` models; each book's file and cover live in their own folder under Application Support, found by the book's id, because the app container's path changes between installs.
- **Mature content is turned on only on the web.** Under App Review Guideline 1.2, adult content from a web service must be off by default and turned on through a website. The iOS app offers Everyone and Teen and links to the web app in `web/` (app.chek.page), where adults turn on Mature after confirming their age. Don't add a way to turn it on in the app.
- **Android.** The Android app in `android/` is Kotlin and Jetpack Compose with Material 3, package `page.chek.app`, for Android 9 (minSdk 28) or later. It looks like the iOS app, with the same brand colors, and feels like Android. EPUB, text, Markdown and source chapters are read with Chek Reader for the web (`@readchek/reader`) in a WebView, from a copy of chek-reader's `Web/dist` in `app/src/main/assets/reader`. Comics are drawn natively, and PDFs with `PdfRenderer`. The Mature rule above applies here too, under Google Play's policy: the app offers Everyone and Teen and links to the web app for Mature.
- **The server bundles the web app.** The Chek server's image builds `web/` from this repository's `main` with `bun run build:server` and serves the whole app at its root, with the admin panel at `/admin`. Keep that build working, and every screen working both there and on app.chek.page.
- **The web app** in `web/` is SolidJS with TanStack Router, built with Vite and run with Bun, and deployed to Cloudflare as static files. It talks to each person's server from the browser with a bearer token, never cookies. It looks like the iOS app and chek.page: Tailwind CSS with the brand tokens in `web/src/styles.css` (blue, paper, mist and butter, Bricolage headlines, DM Sans text), and [solid-ui](https://www.solid-ui.com) components in `web/src/components/ui`. Those are solid-ui's own source, built on Kobalte, restyled with the brand tokens. Their animations are cut down to a short fade and a slight scale. When a screen needs a component that isn't there yet, copy it from solid-ui rather than writing one. Fonts are served from the site, since its content security policy allows nothing else.
- **The demo runs on no server.** demo.chek.page is the web app built with `--mode demo` (`bun run deploy:demo`, deployed by `.github/workflows/deploy-demo.yml`). It answers the API in the browser from a snapshot of a seeded Chek server's library (`web/src/demo/answer.ts`), and keeps reading positions in the browser. A Worker (`web/src/demo/worker.ts`) answers the same API for the iOS app's Try the Demo. The snapshot is pinned in `web/demo-snapshot.json` and kept on assets.chek.page. To change the demo's books, seed a server with readchek/chek's `deploy/demo`, then run `bun scripts/demo-snapshot.ts` and `bun scripts/demo-pack.ts` in `web/`, upload the parts, and commit `demo-snapshot.json`. `bun run dev:demo` runs the demo locally.
- **Positions** are Chek Reader `Locator` values, stored as their Readium-compatible JSON.
- **State.** Every value has one owner allowed to change it: a store, a screen model or a view's own `@State`. Phases are enums, not booleans, and stored data is versioned in `ChekSchema`. [docs/architecture.md](docs/architecture.md) has the layers and rules; read it before adding a screen, store or model.

## Layout

| Path | Contents |
| --- | --- |
| `apple/` | The iOS and iPadOS app (`Chek.xcodeproj`), unit tests in `ChekTests`, App Store art |
| `android/` | The Android app; see [android/README.md](android/README.md) |
| `web/` | The web app, admin panel and demo; code in `src/app`, `src/admin`, `src/demo` |
| `docs/` | [architecture.md](docs/architecture.md), [design.md](docs/design.md), [language.md](docs/language.md) and [decision records](docs/adr/README.md) |

Read [docs/design.md](docs/design.md) before changing a screen and
[docs/language.md](docs/language.md) before writing user-facing text.

## Build and test

The iOS app needs a Mac with Xcode 27:

```sh
xcodebuild test -project apple/Chek.xcodeproj -scheme Chek \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' CODE_SIGNING_ALLOWED=NO
```

CI runs those tests in a simulator of its own named "Chek CI". To only build,
use `xcodebuild build` with `-destination 'generic/platform=iOS Simulator'`.

Android needs JDK 21 and the Android SDK with `platforms;android-37.2`. In `android/`:

```sh
./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease
```

The web app, in `web/`:

```sh
bun install --frozen-lockfile
bun run typecheck && bun run lint && bun run format:check && bun run test && bun run build
bun run test:a11y      # every screen of that build in Chrome, or the browser CHROME_PATH names
bun run build:server   # what the Chek server bundles
bun run dev            # http://localhost:18358
bun run dev:server     # the same over a Chek server on this computer
bun run dev:demo       # the demo, with no server
```

`test:a11y` runs axe on every screen, drives the keyboard and fails each request
in turn. Add new screens to the list in `web/a11y/checks.ts`.

A pull request runs CI's jobs for the folders it changes. The merge queue and
`main` run all of them: the iOS app, `web/`, and the Android app's unit tests
and release build. "All checks" is the one check a merge needs. When something
fails, its last lines say what, so read that job first. A pull request that
changes `android/` also gets an APK from the Android release workflow.

Before you push, build what you changed and run the tests. Tests cover logic that
doesn't need a screen: address parsing, titles, statuses, settings, decoding. Add
one when you fix a bug in such code. If your environment can't build the app, say
so in the PR rather than guessing.

## Gotchas

- Every push to `main` that changes `web/` deploys app.chek.page and
  demo.chek.page. The Chek server's image also builds `web/` from this
  repository, at the commit its `Dockerfile` pins.
- `@readchek/reader` in `web/package.json` is pinned to a chek-reader commit and
  the iOS package to a release. Android keeps its own copy of `Web/dist` in
  `android/app/src/main/assets/reader`, so a reader fix has three places to land.
- Text on the accent color needs the button blue, or it's hard to read in dark
  mode: `filledButtonColors()` and `choiceButtonColors()` on Android,
  `.filledButtonTint()` on iOS.
- A change to a SwiftData model needs a new `ChekSchema` version and a migration
  stage. Never edit a shipped version.
- A reader reports a location when a book opens and when its pages are laid
  out again (a new width, a turned phone, a new text size), not only when a
  page is turned. Only a turn is a new place to save: the page that holds a
  place starts before it, so saving it would move the place back for every
  device. Chek Reader's `turned` says which it was for books, and
  `stillShows` in `web/src/app/reader/places.ts` and `NewPlaces` on Android
  decide for comics and PDFs. On iOS, `KeptPlace` decides from the reader's
  `turnedLocation`.
- The app talks to servers of different versions. Don't require an endpoint or
  field that older Chek servers lack without a fallback.

## Code conventions

- **Swift 6 language mode** with strict concurrency. Code is main-actor by default (`SWIFT_DEFAULT_ACTOR_ISOLATION = MainActor`); mark file and parsing work `nonisolated` or `@concurrent` so it stays off the main thread.
- **SwiftUI.**
  - Use `@Observable`, and keep fast-changing values such as the reader's `location` out of views that don't need them.
  - Use `.leading` and `.trailing`, never left and right.
  - Don't use soft-deprecated APIs such as `NavigationView` or the old `onChange`.
- **Web data loading.** In `web/`, import `createResource` from `src/lib/resource.ts`, never from `solid-js`. Solid's own resources suspend the router's transition, so a screen would stay hidden until every request on it answered. Show placeholders while a resource is undefined instead.
- **Web accessibility.** In `web/`, every screen's content is in the `main` that `ScreenFocus` moves focus to. Leave focus outlines to the one rule in `styles.css`. When a button repeats down a list, finish its name with `sr-only` text rather than an `aria-label`, so what's seen stays in its name.
- **Accessibility in the apps.** The reader's controls stay up while VoiceOver, TalkBack or Switch Control is on, since its middle tap can't be reached with them: on iOS through `ReaderSession.keepsControls`, on Android through `rememberKeepsControls()`. A slider through pages moves by a page and says the page. Anything drawn over a cell to take its taps also needs the cell's accessibility action.
- **Web grids that can grow long.** In `web/`, a cover grid fed by a paged list uses `LongCoverGrid` from `src/app/Shelf.tsx`, which draws only the rows near the screen once the list passes 240 items. `CoverGrid` is for grids that stay short.
- **Localization.** User-facing strings go through `Localizable.xcstrings`.
- **Style.** Four-space indentation, one type per file where practical, and comments that explain why rather than what.

## Pull requests

- Branch from `main`, keep each PR to one change, and merge by squash. Merging
  deploys the web app, so merge only with a maintainer's approval.
- `main` only takes changes from the merge queue. Press "Merge when ready" or
  turn on auto-merge. A direct merge or push is refused.
- Fill in the PR template with "Before", "After" and "How" in plain language.
- Update the README when requirements or usage change, and this file when a
  convention or decision changes.

## Skills

`.claude/skills` has the repeated workflows: `verify`, `update-reader-assets`
and `update-demo`.
