import {
  For,
  type JSX,
  Match,
  Show,
  Switch,
  batch,
  createEffect,
  createMemo,
  createSignal,
  on,
  onCleanup,
  onMount,
} from "solid-js"
import { Link } from "@tanstack/solid-router"
import { cn } from "../lib/cn.ts"
import { ChevronLeft, ChevronRight } from "../components/icons.tsx"
import { Failure } from "../components/Notice.tsx"
import { Button } from "../components/ui/button.tsx"
import { Skeleton } from "../components/ui/skeleton.tsx"
import type { createPagedList } from "./paged.ts"
import { type GridLayout, gridLayout } from "./window.ts"

/**
 * Where a cover leads: a publication in the reader, a series' page, a
 * site's series, or a chapter from a site in the reader. `server` is the
 * account's key.
 */
export type Destination =
  | { server: string; read: number }
  | { server: string; series: number }
  | { server: string; site: string; siteSeries: string }
  | { server: string; site: string; siteSeries: string; chapter: string; title: string }

/** A cover and its caption, leading to `to`. */
function CoverCard(props: { to: Destination; cover: JSX.Element; title: string; detail?: string }) {
  const body = () => (
    <>
      <div class="transition-transform duration-200 group-hover:-translate-y-0.5 group-active:scale-[0.98]">
        {props.cover}
      </div>
      <p class="mt-2 line-clamp-2 text-[15px] leading-snug">{props.title}</p>
      <Show when={props.detail}>
        <p class="mt-0.5 truncate text-[13px] text-muted-foreground">{props.detail}</p>
      </Show>
    </>
  )
  const style = "group block rounded-md"
  return (
    <Switch>
      <Match when={"read" in props.to && props.to}>
        {(to) => (
          <Link
            to="/read/$server/$publicationId"
            params={{ server: to().server, publicationId: String(to().read) }}
            class={style}
          >
            {body()}
          </Link>
        )}
      </Match>
      <Match when={"chapter" in props.to && props.to}>
        {(to) => (
          <Link
            to="/chapter/$server/$extensionId"
            params={{ server: to().server, extensionId: to().site }}
            search={{ series: to().siteSeries, chapter: to().chapter, title: to().title }}
            class={style}
          >
            {body()}
          </Link>
        )}
      </Match>
      <Match when={"siteSeries" in props.to && props.to}>
        {(to) => (
          <Link
            to="/sites/$server/$extensionId/series"
            params={{ server: to().server, extensionId: to().site }}
            search={{ id: to().siteSeries }}
            class={style}
          >
            {body()}
          </Link>
        )}
      </Match>
      <Match when={"series" in props.to && props.to}>
        {(to) => (
          <Link
            to="/shared/$server/series/$seriesId"
            params={{ server: to().server, seriesId: String(to().series) }}
            class={style}
          >
            {body()}
          </Link>
        )}
      </Match>
    </Switch>
  )
}

// Shelves hide their scrollbar and move by swipe. A mouse can't swipe, so
// on a device with one each shelf that overflows gets a pair of arrows.
const mouse = matchMedia("(hover: hover) and (pointer: fine)")

/** A titled row of covers that scrolls sideways, as the iOS app's shelves, with an `action` such as "See all". */
export function Shelf(props: {
  title: string
  detail?: string
  action?: JSX.Element
  children: JSX.Element
}) {
  let row: HTMLUListElement | undefined
  const [reach, setReach] = createSignal({ back: false, forward: false })

  onMount(() => {
    if (!row || !mouse.matches) return
    const list = row
    // Which way the row can still move. `scrollLeft` runs negative in a
    // right-to-left page, so the distance from each end is what counts.
    const measure = () => {
      const left = Math.abs(list.scrollLeft)
      const room = list.scrollWidth - list.clientWidth
      setReach({ back: left > 1, forward: room - left > 1 })
    }
    measure()
    list.addEventListener("scroll", measure, { passive: true })
    const observer = new ResizeObserver(measure)
    observer.observe(list)
    for (const child of list.children) observer.observe(child)
    const children = new MutationObserver(() => {
      for (const child of list.children) observer.observe(child)
      measure()
    })
    children.observe(list, { childList: true })
    onCleanup(() => {
      list.removeEventListener("scroll", measure)
      observer.disconnect()
      children.disconnect()
    })
  })

  // Most of a screenful at a time, so the last cover seen stays in view as a landmark.
  const turn = (direction: 1 | -1) => {
    if (!row) return
    const sign = getComputedStyle(row).direction === "rtl" ? -1 : 1
    row.scrollBy({
      left: direction * sign * row.clientWidth * 0.8,
      behavior: matchMedia("(prefers-reduced-motion: reduce)").matches ? "auto" : "smooth",
    })
  }

  const arrow = (direction: 1 | -1) => (
    <Button
      variant="outline"
      size="sm"
      class="size-8 rounded-full px-0 [&_svg]:size-4"
      aria-label={`Scroll ${props.title} ${direction > 0 ? "forward" : "back"}`}
      disabled={direction > 0 ? !reach().forward : !reach().back}
      onClick={() => turn(direction)}
    >
      {direction > 0 ? <ChevronRight /> : <ChevronLeft />}
    </Button>
  )

  return (
    <section class="mb-10">
      <div class="mb-4 flex items-baseline justify-between gap-4">
        <h2 class="flex min-w-0 items-baseline gap-2 text-[22px] leading-tight tracking-[-0.03em]">
          {props.title}
          <Show when={props.detail}>
            <span class="font-sans text-sm font-normal tracking-normal text-muted-foreground">
              {props.detail}
            </span>
          </Show>
        </h2>
        <div class="flex items-center gap-3 self-center">
          {props.action}
          <Show when={reach().back || reach().forward}>
            <div class="hidden gap-1.5 md:flex">
              {arrow(-1)}
              {arrow(1)}
            </div>
          </Show>
        </div>
      </div>
      <ul
        ref={(element) => (row = element)}
        class="-mx-5 -mt-2 flex snap-x scroll-px-5 gap-4 overflow-x-auto px-5 py-2 [scrollbar-width:none] sm:-mx-8 sm:scroll-px-8 sm:px-8"
      >
        {props.children}
      </ul>
    </section>
  )
}

/** One cover on a shelf with its caption. `featured` ones are larger, as Continue Reading's. */
export function ShelfItem(props: {
  to: Destination
  cover: JSX.Element
  title: string
  detail?: string
  featured?: boolean
}) {
  return (
    <li class={cn("shrink-0 snap-start", props.featured ? "w-40 sm:w-48" : "w-32 sm:w-36")}>
      <CoverCard to={props.to} cover={props.cover} title={props.title} detail={props.detail} />
    </li>
  )
}

const gridStyle =
  "grid grid-cols-[repeat(auto-fill,minmax(7.5rem,1fr))] gap-x-4 gap-y-6 sm:grid-cols-[repeat(auto-fill,minmax(9rem,1fr))]"

/** Covers in rows that fill the width, as the iOS app's library grids. */
export function CoverGrid(props: { children: JSX.Element; class?: string; hidden?: boolean }) {
  return (
    <ul aria-hidden={props.hidden} class={cn(gridStyle, props.class)}>
      {props.children}
    </ul>
  )
}

// A grid of thousands of covers is slow to lay out and scroll, and slower
// to build again when coming back to it. Past this many items only the
// rows near the screen are drawn. Shorter grids are drawn whole, so the
// browser's find-in-page reaches every title in them.
const drawWholeUpTo = 240
/** Rows in a chunk, the unit that is drawn or left out. */
const chunkRows = 4
/** How far past the screen's edges rows stay drawn, in pixels. */
const drawnMargin = 1200

// What long grids keep for coming back to them: each chunk's height, so
// the page is as long as it was and Back lands on the same row.
type KeptHeights = { tracks: string; heights: (number | undefined)[] }
const keptHeights = new Map<string, KeptHeights>()
const keptHeightsLimit = 12

/**
 * A cover grid for a list that can grow to thousands of items. It looks
 * like `CoverGrid`, and once the list is long it draws only the rows near
 * the screen, with spacers standing in for the rest. `children` draws one
 * item as a `GridItem`. A grid with a `name` comes back at the length it
 * had, like the list `createPagedList` keeps under the same name.
 */
export function LongCoverGrid<T>(props: {
  each: readonly T[]
  children: (item: T) => JSX.Element
  name?: string
}) {
  let list: HTMLUListElement | undefined
  const before = props.name ? keptHeights.get(props.name) : undefined
  let heights: (number | undefined)[] = before?.heights ?? []
  // The grid's column widths as CSS reports them, such as "144px 144px".
  // Heights hold only for the widths they were measured at.
  let widths = before?.tracks ?? ""
  const [columns, setColumns] = createSignal(widths ? widths.split(" ").length : 1)
  // Undefined until the grid is measured: how many columns fit isn't known
  // before it is on the page.
  const [shown, setShown] = createSignal<GridLayout>()

  const long = () => props.each.length > drawWholeUpTo
  const chunkSize = () => columns() * chunkRows
  // The parts of the list that are on the page, as [start, end) in items.
  // The layout is kept up even while the grid is short and drawn whole, so
  // it's already right on the frame the list grows long.
  const ranges = (): (readonly [number, number])[] => {
    const count = props.each.length
    if (!long()) return [[0, count]]
    const current = shown()
    if (!current) return [[0, Math.min(chunkSize(), count)]]
    return current.runs.map(
      ([first, last]) => [first * chunkSize(), Math.min((last + 1) * chunkSize(), count)] as const,
    )
  }
  // Spacers go through the same list as the items, so that items which stay
  // on the page are never built again, wherever the spacers move to.
  const spacerMarks = [{ spacer: 0 }, { spacer: 1 }, { spacer: 2 }]
  const entries = createMemo((): readonly (T | (typeof spacerMarks)[number])[] => {
    if (!long()) return props.each
    const heights = shown()?.spacers ?? []
    const all: (T | (typeof spacerMarks)[number])[] = []
    ranges().forEach(([start, end], run) => {
      if (heights[run]) all.push(spacerMarks[run]!)
      for (let index = start; index < end; index++) all.push(props.each[index]!)
    })
    const last = ranges().length
    if (heights[last]) all.push(spacerMarks[last]!)
    return all
  })

  let settled = false
  /** A chunk's height where none has been measured, from the last measure. */
  let lastEstimate = 0
  /** The first item on the screen at the last measure, and where it was. */
  let lastHeld: { index: number; top: number } | undefined
  let frame: number | undefined
  const soon = () => {
    frame ??= requestAnimationFrame(() => {
      frame = undefined
      measure()
    })
  }
  const cards = () => list!.querySelectorAll<HTMLElement>(":scope > li:not([data-spacer])")
  /** Where in the list the card at `at` on the page is, and the other way round. */
  const indexAt = (drawn: (readonly [number, number])[], at: number) => {
    for (const [start, end] of drawn) {
      if (at < end - start) return start + at
      at -= end - start
    }
    return -1
  }
  const placeOf = (drawn: (readonly [number, number])[], index: number) => {
    let at = 0
    for (const [start, end] of drawn) {
      if (index >= start && index < end) return at + index - start
      at += end - start
    }
    return -1
  }

  const measure = () => {
    if (!list?.isConnected) return
    const style = getComputedStyle(list)
    const tracks = style.gridTemplateColumns.split(" ")
    const gap = parseFloat(style.rowGap) || 0
    const size = tracks.length * chunkRows
    const count = props.each.length
    const chunks = Math.ceil(count / size)
    const current = shown()
    const items = cards()
    const drawn = ranges()
    const reflowed = style.gridTemplateColumns !== widths
    widths = style.gridTemplateColumns

    let estimate: number
    if (reflowed) {
      // Rows hold different items now, so no height measured before holds,
      // and the items on the page no longer start at a chunk's first row.
      // Go by how far apart their rows are until the next measure.
      heights = []
      const [start, end] = drawn.reduce((a, b) => (b[1] - b[0] > a[1] - a[0] ? b : a))
      const from = placeOf(drawn, start)
      const rows = Math.floor((end - start - 1) / tracks.length)
      const apart =
        rows > 0 && items[from + rows * tracks.length]
          ? (items[from + rows * tracks.length]!.getBoundingClientRect().top -
              items[from]!.getBoundingClientRect().top) /
            rows
          : // Nothing to go by: guess from a cover's shape and two lines of caption.
            parseFloat(tracks[0] ?? "") * 1.5 + 64 + gap
      estimate = chunkRows * apart - gap
    } else {
      // Chunks on the page say how tall they are; they stand in for
      // themselves at that height once they're scrolled away.
      for (const [start, end] of drawn) {
        for (let chunk = Math.ceil(start / size); ; chunk++) {
          const stop = Math.min((chunk + 1) * size, count)
          if (chunk * size >= stop || stop > end) break
          const first = items[placeOf(drawn, chunk * size)]
          const last = items[placeOf(drawn, stop - 1)]
          if (!first || !last) break
          heights[chunk] = last.getBoundingClientRect().bottom - first.getBoundingClientRect().top
        }
      }
      // The last chunk can be short of rows, so it doesn't count toward the usual height.
      const whole = heights.filter(
        (height, chunk): height is number => height !== undefined && (chunk + 1) * size <= count,
      )
      estimate = whole.length
        ? whole.reduce((sum, height) => sum + height, 0) / whole.length
        : lastEstimate
    }
    lastEstimate = estimate

    // The first item on the screen is held where it is while chunks around
    // it are swapped with spacers or change how many columns they fill.
    let held: { index: number; top: number } | undefined
    if (reflowed) {
      // The page has already been laid out in the new columns, so what is
      // at the top of the screen now isn't what was there. Go by the last
      // measure before the change.
      held = lastHeld
    } else {
      for (let at = 0; at < items.length; at++) {
        const box = items[at]!.getBoundingClientRect()
        if (box.bottom > 0) {
          held = { index: indexAt(drawn, at), top: box.top }
          break
        }
      }
      lastHeld = held
    }

    // A card with keyboard focus stays on the page wherever the screen goes.
    const active = document.activeElement
    const focused = active?.closest("li")
    const focusedAt = focused?.parentElement === list ? [...items].indexOf(focused) : -1
    const keep = focusedAt < 0 ? undefined : Math.floor(indexAt(drawn, focusedAt) / size)

    let top = list.getBoundingClientRect().top
    if (reflowed && held && long()) {
      // The held item's chunk now sits somewhere else in the grid. Work out
      // the layout as if the page were already scrolled to keep it in place.
      const chunk = Math.floor(held.index / size)
      let above = 0
      for (let index = 0; index < chunk; index++) above += (heights[index] ?? estimate) + gap
      const row = Math.floor((held.index - chunk * size) / tracks.length)
      top = held.top - above - (row * ((heights[chunk] ?? estimate) + gap)) / chunkRows
    }
    const next = gridLayout(chunks, heights, estimate, gap, top, innerHeight, drawnMargin, keep)
    const same =
      !reflowed &&
      current !== undefined &&
      next.runs.length === current.runs.length &&
      next.runs.every(
        (run, at) => run[0] === current.runs[at]![0] && run[1] === current.runs[at]![1],
      ) &&
      next.spacers.every((height, at) => Math.abs(height - current.spacers[at]!) <= 0.5)
    if (same) return
    batch(() => {
      setColumns(tracks.length)
      setShown(next)
    })
    // Redrawing can move the focused card within the list, which takes its focus away.
    if (focusedAt >= 0 && active instanceof HTMLElement && active.isConnected) {
      if (document.activeElement !== active) active.focus({ preventScroll: true })
    }
    // What was just drawn is measured on the next frame.
    soon()
    // On the first measure the page hasn't been redrawn yet, and has no place to keep.
    if (!held || !long() || !settled) return
    // Browsers that anchor scrolling keep the page still themselves when
    // a spacer and its chunk differ in height. Not every browser does, and
    // none does it across a change of columns.
    const anchors =
      !reflowed &&
      CSS.supports("overflow-anchor", "auto") &&
      getComputedStyle(document.documentElement).overflowAnchor !== "none"
    if (anchors) return
    const moved = cards()[placeOf(ranges(), held.index)]
    const shift = moved ? moved.getBoundingClientRect().top - held.top : 0
    if (Math.abs(shift) > 0.5) scrollBy(0, shift)
  }

  onMount(() => {
    measure()
    settled = true
    // Scroll events come once a frame, ahead of drawing, so rows are
    // swapped in before the frame that would have shown the gap.
    addEventListener("scroll", measure, { passive: true })
    const observer = new ResizeObserver(soon)
    if (list) observer.observe(list)
    // Rows kept for a focused card follow the focus, and go when it leaves.
    list?.addEventListener("focusin", soon)
    list?.addEventListener("focusout", soon)
    onCleanup(() => {
      removeEventListener("scroll", measure)
      observer.disconnect()
      if (frame !== undefined) cancelAnimationFrame(frame)
      if (!props.name || !long()) return
      keptHeights.delete(props.name)
      keptHeights.set(props.name, { tracks: widths, heights })
      for (const old of keptHeights.keys()) {
        if (keptHeights.size <= keptHeightsLimit) break
        keptHeights.delete(old)
      }
    })
  })
  // More items change how many chunks there are.
  createEffect(on(() => props.each.length, soon, { defer: true }))

  return (
    <ul ref={(element) => (list = element)} class={gridStyle}>
      <For each={entries()}>
        {(entry) => {
          const mark = spacerMarks.find((mark) => mark === entry)
          if (!mark) return props.children(entry as T)
          return (
            <li
              data-spacer
              aria-hidden="true"
              role="presentation"
              class="col-span-full"
              style={{ height: `${shown()?.spacers[mark.spacer] ?? 0}px` }}
            />
          )
        }}
      </For>
    </ul>
  )
}

export function GridItem(props: {
  to: Destination
  cover: JSX.Element
  title: string
  detail?: string
}) {
  return (
    <li class="min-w-0">
      <CoverCard to={props.to} cover={props.cover} title={props.title} detail={props.detail} />
    </li>
  )
}

/** Says a list is on its way, for screen readers, which can't see its placeholder. */
export function Loading() {
  return (
    <p class="sr-only" role="status">
      Loading…
    </p>
  )
}

/** How many a search found, for a status line read as results change. */
export function matchCount(count: number): string {
  return count === 1 ? "1 match" : `${count} matches`
}

/** A grid the shape of one that's loading. */
export function GridPlaceholder(props: { count?: number }) {
  return (
    <>
      <Loading />
      <CoverGrid hidden>
        <For each={Array.from({ length: props.count ?? 12 })}>
          {() => (
            <li>
              <Skeleton class="aspect-[2/3] w-full rounded-md" />
              <Skeleton class="mt-2.5 h-3.5 w-4/5" />
              <Skeleton class="mt-2 h-3 w-1/2" />
            </li>
          )}
        </For>
      </CoverGrid>
    </>
  )
}

/** A shelf the shape of one that's loading, so nothing jumps when it arrives. */
export function ShelfPlaceholder(props: { featured?: boolean }) {
  return (
    <div class="mb-10" aria-hidden="true">
      <Skeleton class="mb-4 h-6 w-44" />
      <div class="flex gap-4 overflow-hidden">
        <For each={[0, 1, 2, 3, 4, 5, 6]}>
          {() => (
            <div class={cn("shrink-0", props.featured ? "w-40 sm:w-48" : "w-32 sm:w-36")}>
              <Skeleton class="aspect-[2/3] w-full rounded-md" />
              <Skeleton class="mt-2.5 h-3.5 w-4/5" />
              <Skeleton class="mt-2 h-3 w-1/2" />
            </div>
          )}
        </For>
      </div>
    </div>
  )
}

/** The end of a list loaded a page at a time: loads more as it nears the screen, and says so when that fails. */
export function ListEnd(props: {
  list: Pick<ReturnType<typeof createPagedList>, "state" | "error" | "retry" | "sentinel">
  class?: string
}) {
  return (
    <>
      <Show when={props.list.state() === "failed"}>
        <div class={props.class ?? "mt-8"}>
          <Failure error={props.list.error()} retry={props.list.retry} />
        </div>
      </Show>
      <div ref={props.list.sentinel} class="h-px" />
    </>
  )
}
