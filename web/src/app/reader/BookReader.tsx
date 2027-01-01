import { Show, createEffect, createSignal, on, onCleanup, onMount } from "solid-js"
import {
  type BookLocation,
  type BookPreferences,
  BookView,
  type Locator,
  type Publication,
  type TocItem,
} from "@readchek/reader"
import { type Reading, createReading, ReaderFrame, isFinished } from "./Frame.tsx"
import { Minus, Plus } from "../../components/icons.tsx"
import { Button } from "../../components/ui/button.tsx"
import { Choice } from "../../components/Choice.tsx"
import { hasTerms } from "./RightsNote.tsx"
import { ContentsDialog } from "./Contents.tsx"
import {
  type BookSettings,
  bookSettings,
  bookSettingsChanged,
  changeBookSettings,
  resetBookSettings,
} from "./settings.ts"
import { ConflictDialog, createReaderKeys, sliderKeys, useCloseReader } from "./shared.tsx"

/** A book to read: the opened file, and where to start and keep its place. */
export type BookSource = Reading & {
  publication: Publication
}

// The page behind the book's own, for each theme. They match the reader
// script's themes, so the frame's edges don't show.
const backgrounds: Record<Exclude<BookPreferences["theme"], "default">, string> = {
  light: "#ffffff",
  sepia: "#f5ecd9",
  dark: "#121212",
}

const sizes = [0.8, 0.9, 1, 1.1, 1.25, 1.4, 1.6, 1.8, 2]

const dark = matchMedia("(prefers-color-scheme: dark)")

/** The title of the entry each contents entry is inside, such as a chapter's part. */
function parentTitles(items: TocItem[], parent?: string, found = new Map<TocItem, string>()) {
  for (const item of items) {
    if (parent) found.set(item, parent)
    parentTitles(item.children, item.title, found)
  }
  return found
}

/** A book open full screen, paged like the iOS app's, with contents, settings and a place kept as you read. */
export function BookReader(props: { book: BookSource }) {
  let element: HTMLDivElement | undefined
  let view: BookView | undefined
  const book = props.book

  const [location, setLocation] = createSignal<BookLocation>()
  const [scrub, setScrub] = createSignal<number>()
  const reading = createReading(book)
  const { arrival, controls, keeper, neighbors } = reading
  const [failure, setFailure] = createSignal<string>()
  const [systemDark, setSystemDark] = createSignal(dark.matches)
  let finished = isFinished(book.start)

  const followSystem = (event: MediaQueryListEvent) => setSystemDark(event.matches)
  dark.addEventListener("change", followSystem)
  onCleanup(() => dark.removeEventListener("change", followSystem))

  const preferences = (settings: BookSettings = bookSettings()): BookPreferences => ({
    ...settings,
    theme: settings.theme === "automatic" ? (systemDark() ? "dark" : "light") : settings.theme,
  })
  const background = () => {
    const theme = preferences().theme
    return theme === "default" ? undefined : backgrounds[theme]
  }

  const size = () => bookSettings().fontScale
  const resize = (step: 1 | -1) => {
    const index = sizes.findIndex((value) => value >= size() - 0.001)
    const nextIndex = Math.min(Math.max((index < 0 ? 2 : index) + step, 0), sizes.length - 1)
    changeBookSettings({ fontScale: sizes[nextIndex]! })
  }
  const pressKey = createReaderKeys({
    close: useCloseReader(),
    larger: () => resize(1),
    smaller: () => resize(-1),
  })
  const rtl = book.publication.metadata.readingProgression === "rtl"

  onMount(() => {
    if (!element) return
    let lastPage: number | undefined
    let prepared = false
    let opened = false
    // A book finished before starts over, since its last page is no
    // place to pick it up again.
    const finishedBefore = isFinished(book.start)
    const order = book.publication.readingOrder
    const last = order[order.length - 1]
    const start: Locator | null =
      arrival === "end" && last
        ? { href: last.href, type: last.type, locations: { progression: 1 } }
        : arrival === "start" || finishedBefore
          ? null
          : book.start
    view = new BookView(
      element,
      book.publication,
      {
        location: (place) => {
          setLocation(place)
          // A page is on screen again, so what stopped the last one is over.
          setFailure(undefined)
          reading.stir()
          setScrub(undefined)
          if (lastPage !== undefined && lastPage !== place.position) controls.read()
          lastPage = place.position
          if (place.atEnd && !prepared) {
            prepared = true
            neighbors?.next?.prepare?.()
          }
          // Only a page turned to is a new place. The page a place opens
          // on starts before it, and so does the one a new width or text
          // size puts under it, which would move the place back for every
          // device. A book with no place gets its first page as one.
          const moved = place.turned || (!opened && start === null)
          opened = true
          // The last page counts as finishing the book however it was reached.
          if (moved || (place.atEnd && !finished)) {
            finished = place.atEnd
            keeper.keep(place.locator)
          }
        },
        tap: () => controls.tap(),
        pointer: () => controls.moved(),
        leave: (toward) => reading.leave(toward),
        // Tab moves focus within the page's frame too, toward the controls.
        key: (key) => (key === "Tab" ? controls.show() : void pressKey(key)),
        externalLink: (url) => {
          if (/^https?:/i.test(url)) open(url, "_blank", "noopener,noreferrer")
        },
        error: (error) =>
          setFailure(
            error instanceof Error ? error.message : "This part of the book couldn't be shown.",
          ),
      },
      {
        frameUrl: `${import.meta.env.BASE_URL}reader-frame/frame.html`,
        preferences: preferences(),
        ends: reading.ends,
      },
      start,
    )
    element.focus({ preventScroll: true })
    onCleanup(() => view?.destroy())
  })

  // Settings, and the system's look for the automatic theme, apply as they change.
  createEffect(
    on(
      () => preferences(),
      (chosen) => void view?.setPreferences(chosen),
      { defer: true },
    ),
  )

  const total = () => location()?.positionCount ?? book.publication.positionCount
  const shownPosition = () => scrub() ?? location()?.position ?? 1
  const label = () => {
    const place = location()
    if (!place) return ""
    if (scrub() !== undefined) return scrubLabel(shownPosition())
    if (place.edge === "after") return "Finished"
    const page = `Page ${place.page + 1} of ${place.pageCount}`
    return place.chapter ? `${place.chapter.title} · ${page}` : page
  }
  const progressionOf = (position: number) => (position - 1) / total()
  const parents = parentTitles(book.publication.toc)
  // While dragging, where the book would open: the chapter, with the part
  // it's in, since many books number chapters again in each part.
  const scrubLabel = (position: number) => {
    const chapter = view?.chapterAt(progressionOf(position))
    if (!chapter) return `Position ${position} of ${total()}`
    const parent = parents.get(chapter)
    return parent ? `${parent} · ${chapter.title}` : chapter.title
  }
  const percent = () => {
    const progress =
      scrub() === undefined
        ? (location()?.locator.locations?.totalProgression ?? 0)
        : progressionOf(shownPosition())
    return `${Math.round(progress * 100)}%`
  }

  const slider = sliderKeys({
    rtl: () => rtl,
    turn: (forward) => {
      const place = location()
      // Past the ends is another book, which isn't on the slider.
      const atStart =
        place?.edge === "before" || (place?.position === 1 && place.page === 0 && !place.edge)
      if (forward ? place?.atEnd : atStart) return
      return forward ? view?.next() : view?.previous()
    },
    goToEnd: (last) => view?.goToProgression(last ? progressionOf(total()) : 0),
  })

  return (
    <ReaderFrame
      reading={reading}
      ref={(node) => (element = node)}
      label="Book"
      background={background()}
      motion="turn"
      rtl={rtl}
      previous={() => void view?.previous()}
      next={() => void view?.next()}
      subtitle={location()?.chapter?.title}
      status={scrub() === undefined && label()}
      contents={(book.publication.toc.length > 0 || hasTerms(book.rights)) && "Contents"}
      settings={
        <>
          <div class="grid gap-2">
            <span class="text-sm font-semibold">Text size</span>
            <div class="flex items-center justify-between gap-3 rounded-xl bg-muted p-1">
              <Button
                variant="ghost"
                size="sm"
                class="size-9 px-0"
                aria-label="Smaller text"
                aria-keyshortcuts="-"
                disabled={size() <= sizes[0]!}
                onClick={() => resize(-1)}
              >
                <Minus />
              </Button>
              <span class="text-sm font-semibold tabular-nums">{Math.round(size() * 100)}%</span>
              <Button
                variant="ghost"
                size="sm"
                class="size-9 px-0"
                aria-label="Larger text"
                aria-keyshortcuts="+"
                disabled={size() >= sizes[sizes.length - 1]!}
                onClick={() => resize(1)}
              >
                <Plus />
              </Button>
            </div>
          </div>
          <Choice
            label="Theme"
            value={bookSettings().theme}
            options={[
              { value: "automatic", label: "Auto" },
              { value: "light", label: "Light" },
              { value: "sepia", label: "Sepia" },
              { value: "dark", label: "Dark" },
            ]}
            onChange={(theme) => changeBookSettings({ theme })}
          />
          <Choice
            label="Font"
            value={bookSettings().font}
            options={[
              { value: "default", label: "Book's" },
              { value: "serif", label: "Serif" },
              { value: "sans", label: "Sans serif" },
            ]}
            onChange={(font) => changeBookSettings({ font })}
          />
          <Choice
            label="Line spacing"
            value={String(bookSettings().lineHeight)}
            options={[
              { value: "0", label: "Book's" },
              { value: "1.4", label: "Tight" },
              { value: "1.65", label: "Roomy" },
              { value: "1.9", label: "Airy" },
            ]}
            onChange={(value) => changeBookSettings({ lineHeight: Number(value) })}
          />
          <Choice
            label="Margins"
            value={String(bookSettings().marginScale)}
            options={[
              { value: "0.5", label: "Narrow" },
              { value: "1", label: "Normal" },
              { value: "1.75", label: "Wide" },
            ]}
            onChange={(value) => changeBookSettings({ marginScale: Number(value) })}
          />
          <Button
            variant="outline"
            size="sm"
            class="justify-self-start"
            disabled={!bookSettingsChanged()}
            onClick={resetBookSettings}
          >
            Reset
          </Button>
        </>
      }
      slider={{
        ref: slider,
        label: "Place in the book",
        min: 1,
        max: Math.max(total(), 2),
        value: shownPosition(),
        text: `${scrubLabel(shownPosition())}, ${percent()}`,
        disabled: total() < 2,
        onDrag: setScrub,
        onDrop: (position) => void view?.goToProgression(progressionOf(position)),
      }}
      caption={
        <p class="flex min-w-0 justify-center gap-3 text-[13px] text-muted-foreground tabular-nums">
          <span class="min-w-0 truncate">{label()}</span>
          <span>{percent()}</span>
        </p>
      }
    >
      <Show when={failure()}>
        <div class="absolute inset-x-0 top-24 z-10 flex justify-center px-4">
          <p role="alert" class="max-w-md rounded-2xl border bg-card p-4 text-[15px] shadow-xl">
            {failure()}
          </p>
        </div>
      </Show>
      <ContentsDialog
        open={reading.contents()}
        rights={book.rights}
        onOpenChange={reading.showContents}
        items={book.publication.toc}
        current={location()?.chapter}
        choose={(item) => {
          reading.showContents(false)
          void view?.goToHref(item.href)
          controls.hide()
        }}
      />

      <ConflictDialog
        keeper={keeper}
        place={(other) => {
          const progress = other.locator?.locations?.totalProgression
          return progress === undefined ? "another place" : `${Math.round(progress * 100)}%`
        }}
        onTake={(other) => {
          if (!other.locator || !view) return
          finished = isFinished(other.locator)
          void view.goTo(other.locator)
        }}
      />
    </ReaderFrame>
  )
}
