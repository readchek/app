---
name: verify
description: Run the checks for whichever Chek app you changed (iOS, Android or web) before pushing.
---

Run only what matches the folders you changed.

- `apple/` (needs a Mac with Xcode 27):
  `xcodebuild test -project apple/Chek.xcodeproj -scheme Chek -destination 'platform=iOS Simulator,name=iPhone 18 Pro' CODE_SIGNING_ALLOWED=NO`
- `android/` (needs JDK 21 and the Android SDK), in `android/`:
  `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:assembleRelease`
- `web/`, in `web/`:
  `bun install --frozen-lockfile && bun run typecheck && bun run lint && bun run format:check && bun run test && bun run build && bun run build:server && bun run test:a11y`

After a failure, re-run only what failed. A UI change also needs a screenshot
from the platform you changed. Report a check you couldn't run as not run.
