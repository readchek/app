# Big libraries on iOS and Android

How the two apps are measured with 10,000 books on the device, what the
measurements found, and what still needs a phone in hand.

## Run the benchmarks

Both fill a library with the same 10,000 made-up books: half comics in
series, a third started, a tenth finished.

**iOS.** `apple/ChekTests/LibraryBenchmarkTests.swift` runs with the unit
tests, so every CI run has the numbers for its commit. Search the iOS job's
log for `BENCH ios`. Locally:

```sh
xcodebuild test -project apple/Chek.xcodeproj -scheme Chek \
  -destination 'platform=iOS Simulator,name=iPhone 18 Pro' CODE_SIGNING_ALLOWED=NO \
  -only-testing:ChekTests/LibraryBenchmarkTests | grep 'BENCH ios'
```

It uses a SwiftData store on disk and the queries the screens build
(`LibraryWindow.descriptor`, `HomeQueries`, `Book.predicate`). Three of its
tests put real views in a window: Home and the Library under a reader while
pages turn, the Library screen appearing, and the Library screen scrolled a
screen at a time.

**Android.** In `android/`:

```sh
./gradlew :app:testDebugUnitTest --tests '*LibraryBenchmark*' -Pbench
```

Read the `BENCH android` lines or `app/build/bench/library.json`.
`-Pbench.items=50000` changes the size. It runs the app's own code
(`arrange`, `matching`, `continueReading`, `ProgressStore`, `StoreFiles`) on
the computer's JVM, not on a phone, so use it to compare commits. Run it a
few times: single runs vary by about a fifth.

## What was found (31 December 2026)

iOS numbers are from CI's iPhone simulator on the Mac mini, a debug build.
Android numbers are the median of three runs on a 4-core Linux VM's JVM.
A phone is slower than both. All times are milliseconds of the main thread
unless said otherwise.

### iOS

| What | Before | After |
| --- | --- | --- |
| A page turn, reader opened from Home | 123 | 3.8 |
| A page turn, reader opened from the Library | 98 to 107 for the Library alone | 20.5 |
| The Library screen appears | 140 | 49 |
| Home's Continue Reading query | 36 (3,000 books read) | 0.9 (20 read) |
| Home's Recently Added query | 69 (6,666 read) | 0.9 (20 read) |
| The Now Reading bar's query | 35 (3,000 read) | 0.6 (1 read) |
| Search, 50 results | 6 | 6 |
| Search within the Library, 500 results | 12 | 12 |

The screens under the reader stay alive, and SwiftData runs their queries
again each time a page turn saves your place. Home and the Now Reading bar
asked for every matching book and showed twenty or one. They now ask for
what they show. The Library asked for all 10,000; it now asks for the first
1,000 in the chosen order and for twice as many each time you come within
200 books of the end (`LibraryWindow`). Libraries under 1,000 books are
fetched whole, as before.

**What fetching in parts costs.** When more books arrive, the grid takes
about 100 ms at 800 books down and 170 ms at 1,800 down, and by that slope
roughly 0.3 s near 3,800 and 0.6 s near 7,800. Before, nothing stalled after
the screen appeared. Someone who scrolls to the bottom of 10,000 books
meets four stalls. Select All fetches everything, and from then until the
order or filter changes, a page turn costs what it did before.

Not changed: fetching the whole library still takes 110 to 153 ms, depending
on the order, whenever everything is needed.

### Android

| What | Before | After |
| --- | --- | --- |
| Select All, Mark as Finished: main thread | 1,213 | 0.7 |
| Select All, Mark as Finished: until saved | 77,128 | 8 |
| Select All, Mark as Unread: main thread | 1,075 | 2.5 |
| Arrange the Library by Recent | 20 | 6.5 |
| Arrange with the Books or Comics filter | 10 | 2.5 to 3 |
| Arrange by Title | 15 | 11 |
| Search, one letter | 16 | 6 |
| Search, one word | 3 | 3 |
| Read `library.json` at launch, cold | 108 | 119 (unchanged, now off the main thread) |
| Read `positions.json` at launch, cold | 42 | 46 (unchanged, now off the main thread) |
| Turn the library into text and write it, after adding a book | 14, the text on the main thread | 17, all on the store thread |

Marking 10,000 books changed places one at a time. Each change copied the
whole map of places and queued a rewrite of the whole file, about 1 MB,
10,000 times. `ProgressStore.saveAll` and `removeAll` now make one change,
and `StoreFiles.writeLater` skips a queued write while a newer one for the
same file waits.

Two changes have no number here, because they move work off the main
thread and only a phone shows what that's worth: both stores start reading
at launch on another thread, and `library.json` is written on the store
thread.

Memory for 10,000 books and 5,334 places is about 4 MB of heap, and the two
files are 2.4 MB and 1.1 MB. Not a problem.

## Check on a phone

None of this was run on a phone. These are the checks that need one.

### iPhone

1. In Xcode, edit the Chek scheme and add the launch argument
   `-ChekBenchmarkBooks 10000`. Run the Debug build on the phone. The first
   launch takes a few seconds longer while the books are added. They have
   no files or covers: they list, sort and search, but don't open.
2. Import three real books or comics too, so there's something to read.
3. Library tab: it should appear at once. Scroll down steadily. Expect a
   short stall near 800 books down and a longer one near 1,800. Tell me if
   either is worse than a blink, or if the grid ever jumps back up.
4. Fling to the bottom several times. The list should keep extending and
   end at 10,003 books.
5. Change Sort By to Title, then Author. The list should go back to the top
   of the new order with no long freeze.
6. More, Select, then More, Select All. The title should say 10,003
   Selected. Mark as Finished, then check the Finished filter shows them.
7. Open one of the real books from the Library tab and turn 20 pages fast.
   Page turns should be as smooth as with an empty library.
8. Same from Home's Continue Reading.
9. Search tab: type "dragon", then one letter. Results should follow typing.
10. Xcode's memory gauge while scrolling the Library: note the peak.

To remove the books, delete the app from the phone.

### Android phone

1. Build and install the debug app: `./gradlew :app:installDebug`.
2. Make the library files and put them on the phone:

   ```sh
   ./gradlew :app:testDebugUnitTest --tests '*LibraryBenchmark*' -Pbench -Pbench.seed
   adb shell am force-stop page.chek.app
   for f in library positions; do
     adb push app/build/bench/seed/$f.json /data/local/tmp/$f.json
     adb shell run-as page.chek.app cp /data/local/tmp/$f.json files/$f.json
   done
   ```

   This replaces the app's library list, so use a phone or emulator whose
   Chek library you don't need. The books have no files or covers.
3. Open the app from cold. Note whether the first screen takes longer than
   with an empty library.
4. Library tab: scroll and fling to the bottom in grid and in list view.
5. More, Sort By: each of the four orders. Then each Show filter.
6. More, Select, Select All, Mark as Finished. The app should not freeze.
   Then Select All, Mark as Unread.
7. Search tab: type "dragon", then one letter.
8. Import a real book and read 20 pages fast.
9. Android Studio's profiler, or `adb shell dumpsys meminfo page.chek.app`,
   after scrolling the Library: note the total.

To undo, clear the app's storage in Settings.

## Not done

- Importing thousands of files at once wasn't measured. Other work was
  changing the importers at the same time.
- Android still decodes both store files whole at launch and rewrites
  `positions.json` whole, off the main thread, on every page turn.
- Cover decoding and its memory were not measured on either platform.
- Shared-library (server) screens page through the server's API and were
  not part of this.
