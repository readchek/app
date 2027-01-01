# Chek for Android

The native Chek app for Android phones and tablets, in Kotlin and Jetpack
Compose with Material 3. It does what the iOS app in `apple/` does, and looks
like it: the same paper and night backgrounds, Chek blue, and Bricolage for
large titles. Everything else follows Android, from the system font to the
back gesture.

## Requirements

- JDK 21 to run Gradle. The app compiles to Java 17 bytecode.
- The Android SDK with platform 37.2 (`platforms;android-37.2`) and build
  tools 36.0.0 (the release workflow also installs 37.0.0). Point `ANDROID_HOME` at it, or set `sdk.dir` in
  `local.properties`.
- Runs on Android 9 (API 28) or later.

## Build

Run these in `android/`:

```sh
./gradlew :app:assembleDebug     # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease   # app/build/outputs/apk/release/app-release.apk
./gradlew :app:installDebug      # onto a connected device or emulator
./gradlew :app:testDebugUnitTest # the unit tests in app/src/test, which need no device
```

Release builds run R8 with resource shrinking. The rules are in
`app/proguard-rules.pro`. On your own machine, release builds are signed with
the debug key, so you can install them for testing.

## Releasing

Releases are APKs on [GitHub Releases](https://github.com/readchek/app/releases),
and chek.page links to the newest one at
`https://github.com/readchek/app/releases/latest/download/chek-android.apk`.

To release:

1. On `main`, raise `versionCode` by one and set `versionName` in
   `app/build.gradle.kts`.
2. Run the **Android release** workflow from the Actions tab. It builds the
   APK, signs it with the release key, checks the signature and publishes
   the release `android-v<versionName>`.

Pull requests that change `android/` run the same build, signed with a
throwaway debug key, and keep the APK as a workflow artifact for seven days.

### The release key

Android installs an update only when it's signed with the same key as the app
on the phone, so every APK, and later the Play Store app, uses one key. It's
a PKCS12 keystore with one key, alias `chek`, and one password for both.

The workflow reads it from two repository secrets:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | The keystore file, base64 encoded |
| `ANDROID_KEYSTORE_PASSWORD` | Its password |

GitHub never shows a secret again after it's saved, so the maintainers keep
the original keystore and password in their own password manager. For the
Play Store, upload this same key as the app signing key when Play App Signing
asks for one, so phones that installed the APK can update from Play. To sign
a build locally with it, set `ANDROID_KEYSTORE_FILE` to the keystore's path
and `ANDROID_KEYSTORE_PASSWORD` to its password.

The debug APK is large, about 75 MB, because it keeps every icon in
`material-icons-extended`. The release APK is about 4.5 MB.

## Trying it without an emulator

[apksim.dev](https://apksim.dev) runs an APK in the browser, which is lighter
than installing the Android emulator. Upload the release APK there. It's much
smaller than the debug one, so it uploads faster. Try the Demo, from Settings
or an empty screen, gives you books to read without a server.

## Structure

Sources are in `app/src/main/java/page/chek/app/`, one package per area, in
the same split as `apple/Chek`:

| Package | Contents |
| --- | --- |
| `nav` | Type-safe routes, the router, and the root tabs (Home, Library, Shared, Search) |
| `home` | Reading Now: what you're reading, following and what's new |
| `library` | The on-device library: import, storage, covers and the grid |
| `reader` | The reading screen: books in a WebView, comics, PDF, controls and positions |
| `shared` | Chek servers: adding one, its libraries, series and downloads |
| `sources` | A server's sources and extensions, following and updates |
| `search` | Searching everything at once |
| `settings` | Settings, appearance and the account sheet |
| `data` | The Chek API client and its models, and the signed-in servers |
| `ui` | The brand theme and components shared across screens |

`AppContainer.kt` holds the app's single stores. Each package adds its own.

## Libraries at home

Most home libraries have no certificate, so Chek reaches them over `http://`.
Android can only allow that for every address or none. The manifest allows it,
and `LocalOnlyCleartext` refuses any `http://` request that leaves the local
network, redirects included. Make every request with `AppContainer.http`, which
carries it.

From Android 17, reaching the local network needs a permission. Screens that
connect to a library ask with `rememberLocalNetworkAccess()`.

## How books are read

Comics are drawn natively from their page images, and PDFs with Android's
`PdfRenderer`. EPUB, plain text, Markdown and source chapters are read with
Chek Reader for the web, the `@readchek/reader` package, in a `WebView`.

The package is in `app/src/main/assets/reader/`, served to the WebView from
an `https` origin by `WebViewAssetLoader`. Most of it is a copy of
chek-reader's `Web/dist`. Three files are the app's own:

- `host.html` is the page the WebView loads, and `host.css` its styles.
- `host.js` drives Chek Reader from the app. The app calls `window.chek` with
  `evaluateJavascript`. The page answers through `ChekHost`, a message
  listener in `reader/BookReader.kt` that only this page is given.

A book is untrusted. `BookReader.kt` answers every request the WebView makes
itself: the reader's assets and the book's file, each with a content security
policy, and nothing else, so a book reaches neither the network nor the
device. Nothing navigates, `ChekHost` hears only the top page at the app's own
origin, and a link out of a book opens only if it's `https` and the reader
agrees. The host page's policy allows no inline styles or scripts, which is
why its styles are in a file.

To take a new Chek Reader release, copy its `Web/dist` over the assets. Leave
out the type declarations and `pdf.js`, which the app doesn't use. With
chek-reader checked out next to this repository, run this in `android/`:

```sh
rsync -a --exclude '*.d.ts' --exclude pdf.js \
	../../chek-reader/Web/dist/ app/src/main/assets/reader/
```

The app's own three files aren't in `Web/dist`, so the copy keeps them. Then open a book of each
kind to check that it still reads.
