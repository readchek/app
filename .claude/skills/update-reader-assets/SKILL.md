---
name: update-reader-assets
description: Move the web, Android and iOS apps to a newer Chek Reader.
---

1. **Web.** In `web/package.json`, set `@readchek/reader` to the new
   chek-reader commit, run `bun install`, and commit `bun.lock`.
2. **Android.** With chek-reader checked out beside this repository at the same
   commit, run in `android/`:
   `rsync -a --exclude '*.d.ts' --exclude pdf.js ../../chek-reader/Web/dist/ app/src/main/assets/reader/`
   `host.html`, `host.css` and `host.js` are the app's own and stay. Check `git status` for
   files the new version no longer has, and delete them.
3. **iOS.** Raise the package version in the Xcode project and update packages
   so `Package.resolved` changes. This needs a chek-reader release tag.
4. Run the `verify` skill, then open a book of each kind on each platform you
   changed: comic, EPUB, PDF, text.
