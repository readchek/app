import { Show, createMemo, createSignal, onCleanup, onMount } from "solid-js"
import { type Reading, createReading, ReaderFrame, isFinished } from "./Frame.tsx"
import { createResource } from "../../lib/resource.ts"
import {
  type ComicLocation,
  ComicView,
  type Locator,
  type PageSource,
  type TocItem,
  comicPageIndex,
} from "@readchek/reader"
import { Choice } from "../../components/Choice.tsx"
import type { Account } from "../accounts.ts"
import { loadImage, loadImageSize } from "../images.ts"
import { ContentsDialog } from "./Contents.tsx"
import { stillShows } from "./places.ts"
import { hasTerms } from "./RightsNote.tsx"
import { type ReadingMode, type SourceDirection, layoutFor, modeNames } from "./modes.ts"
import {
  changeComicSettings,
  comicSettings,
  seriesGuess,
  seriesMode,
  setSeriesGuess,
  setSeriesMode,
} from "./settings.ts"
import {
  ConflictDialog,
  arriveBy,
  createReaderKeys,
  sliderKeys,
  useCloseReader,
} from "./shared.tsx"

/** One of a series' chapters or books, for moving between them without leaving the reader. */
export type SeriesEntry = { title: string; current: boolean; open: () => void }

/** A comic or PDF to read: its pages, and where to start and keep its place. */
export type ComicBook = Reading & {
  pages: PageSource
  /** A PDF's outline. */
  toc?: TocItem[]
  /** Frees what the pages hold once the reader closes, such as an open PDF. */
  release?: () => void
  /** Names the series for how it's chosen to be read, with its server. */
  seriesKey: string
  /** Which way its source says it reads, if it says. */
  direction: SourceDirection
  /** Whether its pages are always pages, as a PDF's are, so there's no way of reading to choose. */
  fixedLayout?: boolean
  /** Everything in its series, in reading order, asked for when the list opens. */
  series?: () => Promise<SeriesEntry[]>
}

/** Pages from paths on the account's server, such as a comic's. */
export function serverPages(account: Account, paths: string[]): PageSource {
  return {
    count: paths.length,
    load: (index) => loadImage(account, paths[index]!),
    size: (index, signal) => loadImageSize(account, paths[index]!, signal),
  }
}

/** A comic open full screen: the pages, and controls that appear on a tap in the middle. */
export function ComicReader(props: { book: ComicBook }) {
  let element: HTMLDivElement | undefined
  let view: ComicView | undefined

  const book = props.book
  const mode = (): ReadingMode => (book.fixedLayout ? "comic" : seriesMode(book.seriesKey))
  const layout = () => layoutFor(mode(), book.direction, seriesGuess(book.seriesKey))
  // What the view made of pages nothing else spoke for.
  const [decided, setDecided] = createSignal<"paged" | "scrolled">()
  const flow = () => {
    const chosen = layout().flow
    return chosen === "automatic" ? decided() : chosen
  }
  const rtl = () => layout().direction === "rtl" && flow() !== "scrolled"

  const count = () => book.pages.count
  const pageOf = (locator: Locator | null) =>
    locator && book.pages.pageIndex
      ? book.pages.pageIndex(locator)
      : comicPageIndex(locator, count())
  const [location, setLocation] = createSignal<ComicLocation>()
  const [scrub, setScrub] = createSignal<number>()
  const reading = createReading(book)
  const { arrival, controls, keeper, neighbors } = reading
  // The page the kept place is on, and whether that place says the book is finished.
  let keptPage: number | undefined
  let finished = isFinished(book.start)
  const [seriesList] = createResource(
    () => (reading.contents() && book.series ? book.series : undefined),
    (list) => list(),
  )
  // + and − zoom a comic's page, as they change a book's text size.
  createReaderKeys({
    close: useCloseReader(),
    larger: () => view?.zoomBy(1.25),
    smaller: () => view?.zoomBy(0.8),
  })

  onMount(() => {
    if (!element) return
    // A chapter finished before starts over, since its last page is no
    // place to pick it up again.
    const finishedBefore = isFinished(book.start)
    const start =
      arrival === "end" ? ("end" as const) : arrival === "start" || finishedBefore ? 0 : book.start
    let lastPage: number | undefined
    let prepared = false
    if (start === book.start) keptPage = pageOf(book.start)
    view = new ComicView(
      element,
      book.pages,
      {
        location: (place) => {
          setLocation(place)
          reading.stir()
          setScrub(undefined)
          if (lastPage !== undefined && lastPage !== place.page) controls.read()
          lastPage = place.page
          // The view exists by its second report; its first comes as it's made.
          queueMicrotask(() => {
            const made = view?.currentFlow
            if (!made) return
            setDecided(made)
            if (layout().flow === "automatic") setSeriesGuess(book.seriesKey, made)
          })
          // The next chapter is fetched while the last pages are read, so
          // going on to it has nothing to wait for.
          if (!prepared && (place.atEnd || place.page >= count() - 3)) {
            prepared = true
            neighbors?.next?.prepare?.()
          }
          // The server counts a book finished only at 1, and a comic's
          // last page starts short of it, so reaching it says so outright.
          const locator = place.atEnd
            ? {
                ...place.locator,
                locations: { ...place.locator.locations, totalProgression: 1 },
              }
            : place.locator
          // A spread that holds the kept page is no newer place than it:
          // keeping the spread's first page would move the place back for
          // a device that shows one page at a time.
          const ends = place.atEnd && !finished
          if (stillShows(place.pages, keptPage) && !ends) return
          keptPage = place.page
          finished = place.atEnd
          keeper.keep(locator)
        },
        tap: () => controls.tap(),
        leave: (toward) => reading.leave(toward),
      },
      {
        spreads: comicSettings().spreads,
        flow: layout().flow,
        direction: layout().direction,
      },
      start,
      reading.ends,
    )
    element.focus({ preventScroll: true })
    onCleanup(() => {
      view?.destroy()
      book.release?.()
    })
  })

  const choose = (chosen: ReadingMode) => {
    setSeriesMode(book.seriesKey, chosen)
    setDecided(undefined)
    view?.setOptions({ flow: layout().flow, direction: layout().direction })
  }

  const shownPage = () => scrub() ?? location()?.page ?? 0
  const pageLabel = () => {
    const place = location()
    if (!place) return ""
    if (scrub() === undefined && place.edge === "after") return "Finished"
    const pages = scrub() === undefined ? place.pages : [shownPage()]
    const first = pages[0]! + 1
    const last = pages[pages.length - 1]! + 1
    return `${first === last ? `Page ${first}` : `Pages ${first}–${last}`} of ${place.count}`
  }
  // What Automatic made of this series, said under the choice.
  const reads = () => {
    const known = layout().reads ?? (decided() === "scrolled" ? "webtoon" : decided() && "comic")
    return known ? modeNames[known] : undefined
  }
  const seriesItems = createMemo((): TocItem[] =>
    (seriesList() ?? []).map((entry, index) => ({
      title: entry.title,
      href: String(index),
      children: [],
    })),
  )
  const hasContents = () =>
    (book.toc?.length ?? 0) > 0 || book.series !== undefined || hasTerms(book.rights)

  const slider = sliderKeys({
    rtl,
    turn: (forward) => {
      const place = location()
      // Past the ends is another chapter, which isn't on the slider.
      if (forward ? place?.atEnd : place?.edge === "before") return
      // A strip can be partway down its first page.
      if (!forward && place?.page === 0 && !place.edge) return view?.goTo(0)
      return forward ? view?.next() : view?.previous()
    },
    goToEnd: (last) => view?.goTo(last ? count() - 1 : 0),
  })

  return (
    <ReaderFrame
      reading={reading}
      ref={(node) => (element = node)}
      label="Pages"
      motion={flow() === "scrolled" ? "scroll" : "turn"}
      rtl={rtl()}
      previous={() => view?.previous()}
      next={() => view?.next()}
      status={scrub() === undefined && pageLabel()}
      contents={hasContents() && (book.toc ? "Contents" : "Chapters")}
      settings={
        <>
          <Show when={!book.fixedLayout}>
            <div class="grid gap-2">
              <Choice
                label="Read as"
                value={mode()}
                options={[
                  { value: "automatic", label: "Auto" },
                  { value: "comic", label: "Comic" },
                  { value: "manga", label: "Manga" },
                  { value: "webtoon", label: "Webtoon" },
                ]}
                onChange={choose}
              />
              <p class="text-[13px] text-muted-foreground">
                <Show when={mode() === "automatic"} fallback={reads()?.does}>
                  <Show when={reads()} fallback="Chek is looking at the pages.">
                    {(found) => (
                      <>
                        Reading as a {found().name.toLowerCase()}. {found().does}
                      </>
                    )}
                  </Show>
                </Show>{" "}
                Kept for this series.
              </p>
            </div>
          </Show>
          {/* Only pages can sit side by side. */}
          <Show when={flow() !== "scrolled"}>
            <Choice
              label="Two pages at once"
              value={comicSettings().spreads}
              options={[
                { value: "automatic", label: "When wide" },
                { value: "single", label: "Never" },
                { value: "double", label: "Always" },
              ]}
              onChange={(spreads) => {
                changeComicSettings({ spreads })
                view?.setOptions({ spreads })
              }}
            />
          </Show>
        </>
      }
      slider={{
        ref: slider,
        label: "Page",
        min: 0,
        max: Math.max(count() - 1, 1),
        value: shownPage(),
        text: `Page ${shownPage() + 1} of ${count()}`,
        disabled: count() < 2,
        onDrag: setScrub,
        onDrop: (page) => view?.goTo(page),
      }}
      caption={
        <p class="text-center text-[13px] text-muted-foreground tabular-nums">{pageLabel()}</p>
      }
    >
      <ContentsDialog
        open={reading.contents()}
        rights={book.rights}
        onOpenChange={reading.showContents}
        title={book.toc ? undefined : "Chapters"}
        loading={!book.toc && !seriesList.error && seriesList() === undefined}
        error={book.toc ? undefined : seriesList.error}
        items={book.toc ?? seriesItems()}
        current={
          book.toc ? undefined : seriesItems().find((_, index) => seriesList()?.[index]?.current)
        }
        choose={(item) => {
          reading.showContents(false)
          if (!book.toc) {
            const entry = seriesList()?.[Number(item.href)]
            if (entry && !entry.current) {
              arriveBy(undefined)
              entry.open()
            }
            return
          }
          const index = pageOf({ href: item.href, type: "application/pdf" })
          if (index !== undefined) view?.goTo(index)
          controls.hide()
        }}
      />

      <ConflictDialog
        keeper={keeper}
        place={(other) => {
          const index = pageOf(other.locator)
          return index === undefined ? "another place" : `page ${index + 1}`
        }}
        onTake={(other) => {
          const index = pageOf(other.locator)
          if (index === undefined) return
          keptPage = index
          finished = isFinished(other.locator)
          view?.goTo(index)
        }}
      />
    </ReaderFrame>
  )
}
