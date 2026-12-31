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
(`LibraryWindow.descriptor`, `HomeQueries`, `Book.predicate`). Two of its
tests put the real Library screen in a window: appearing, and scrolled a
screen at a time. The page-turn tests put the screens' queries in a tab
view under a cover, each drawing only a count. They time SwiftData running
the queries again, not the real cells being redrawn, so read their "after"
numbers as the least a page turn costs.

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
| A page turn, reader opened from Home: Home's three queries | 123 | 3.8 |
| A page turn, reader opened from the Library: the Library's query alone | 98 to 107 | 13 |
| The same with the Now Reading bar's query, in the tab view | not measured | 20.5 |
| The Library screen appears | 140 (the new code fetching everything, as the old did) | 49 |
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
meets four stalls.

**What's fetched stays fetched.** The Library only goes back to the first
1,000 when the order or filter changes. After you scroll past 800 books it
holds 2,000, and after Select All or scrolling to the bottom it holds
everything. From then on a page turn costs more again, up to what it did
before. The page-turn numbers above are for a Library not yet scrolled.

Not changed: fetching the whole library still takes 110 to 153 ms, depending
on the order, whenever everything is needed.

### Android

| What | Before | After |
| --- | --- | --- |
| Select All, Mark as Finished: saving the places, main thread | 1,213 | 0.7 |
| Select All, Mark as Finished: until saved | 77,128 | 8 |
| Select All, Mark as Unread: main thread | 1,075 | 2.5 |
| Arrange the Library by Recent | 20 | 6.5 |
| Arrange with the Books or Comics filter | 10 | 2.5 to 3 |
| Arrange by Title | 15 | 11 |
| Search, one letter | 16 | 6 |
| Search, one word | 3 | 3 |
| Read `library.json` at launch, cold | 108 | 119 (same code, the difference is noise) |
| Read `positions.json` at launch, cold | 42 | 46 (same code) |
| Turn the library into text and write it, after adding a book | 14 | 17 (same code) |

Marking 10,000 books changed places one at a time. Each change copied the
whole map of places and queued a rewrite of the whole file, about 1 MB,
10,000 times. `ProgressStore.saveAll` and `removeAll` now make one change,
and `StoreFiles.writeLater` skips a queued write while a newer one for the
same file waits.

The Mark as Finished rows time saving the places. The app first builds
them, which a reviewer measured at 4 to 5 ms warm and about 25 ms cold for
10,000 books, before and after.

Two changes have no number, because only a phone shows what they're worth.
Both stores start reading at launch on another thread, so the read has a
head start on the first screen; the main thread still waits for whatever
is left when that screen asks. And after adding a book, `library.json` is
turned into text and written on the store thread, where the text used to
be made on the main thread.

Sorting by Title or Author threw, and closed the app, for some libraries
whose titles mix digits of other scripts ("９", "٣") with 0 to 9. That was
there before this work and is fixed: only 0 to 9 sort as numbers.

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

- A Library of exactly 1,000 books with every book picked by hand offers
  Select All where it should offer Deselect All, until one more tap.
- Importing thousands of files at once wasn't measured. Other work was
  changing the importers at the same time.
- Android still decodes both store files whole at launch and rewrites
  `positions.json` whole, off the main thread, on every page turn.
- Cover decoding and its memory were not measured on either platform.
- Shared-library (server) screens page through the server's API and were
  not part of this.
