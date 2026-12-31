# 0005: Android is a native Compose app

Accepted 2026-12.

**Context.** Android needed parity with the iOS app and had to feel like Android.

**Decision.** Kotlin and Jetpack Compose with Material 3 Expressive, themed with
Chek's colors. Text books use Chek Reader for the web in a WebView.

**Consequences.** Features are built twice. The Android app keeps a copy of the
reader's `Web/dist` that has to be updated by hand.
