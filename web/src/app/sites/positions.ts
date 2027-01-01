import { createSignal } from "solid-js"
import type { Locator } from "../client.ts"

// Your place in chapters read straight from a site. The server keeps no
// positions for those, only for series followed into a library, so this
// browser keeps them, as the iOS app keeps them on the device.

/** Where you are in one site chapter. `server` is the account's key. */
export type SitePosition = {
  server: string
  extensionId: string
  seriesId: string
  seriesTitle: string
  chapterId: string
  chapterTitle: string
  /** The series' cover as a path on the server, for Continue Reading. */
  coverUrl: string | null
  direction: "ltr" | "rtl" | null
  /** Null for a chapter marked as finished without being opened. */
  locator: Locator | null
  /** How far through the chapter, from 0 to 1. */
  progression: number
  openedAt: string
}

const storageKey = "chek.sitePositions"
// Enough for a long history without the store growing for ever.
const kept = 1000

function stored(): Record<string, SitePosition> {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(storageKey) ?? "{}")
    return value && typeof value === "object" ? (value as Record<string, SitePosition>) : {}
  } catch {
    return {}
  }
}

const [positions, setPositions] = createSignal(stored())

// Another tab reading on moves this one's places too.
window.addEventListener("storage", (event) => {
  if (event.key === storageKey) setPositions(stored())
})

function key(server: string, extensionId: string, chapterId: string) {
  return `${server}\n${extensionId}\n${chapterId}`
}

export function chapterPosition(
  server: string,
  extensionId: string,
  chapterId: string,
): SitePosition | undefined {
  return positions()[key(server, extensionId, chapterId)]
}

export function savePosition(position: SitePosition) {
  const next = {
    ...positions(),
    [key(position.server, position.extensionId, position.chapterId)]: position,
  }
  const keys = Object.keys(next)
  if (keys.length > kept) {
    keys
      .sort((a, b) => next[a]!.openedAt.localeCompare(next[b]!.openedAt))
      .slice(0, keys.length - kept)
      .forEach((old) => delete next[old])
  }
  try {
    localStorage.setItem(storageKey, JSON.stringify(next))
  } catch {
    // Storage can be refused; the place lasts until the tab closes.
  }
  setPositions(next)
}

// Chapters marked as finished without being opened, by series. Marking a
// long series means hundreds at once, so only their ids are kept.
const finishedKey = "chek.siteFinished"

function storedFinished(): Record<string, string[]> {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(finishedKey) ?? "{}")
    return value && typeof value === "object" ? (value as Record<string, string[]>) : {}
  } catch {
    return {}
  }
}

const [finished, setFinished] = createSignal(storedFinished())

window.addEventListener("storage", (event) => {
  if (event.key === finishedKey) setFinished(storedFinished())
})

function write(storage: string, value: unknown) {
  try {
    localStorage.setItem(storage, JSON.stringify(value))
  } catch {
    // Storage can be refused; the change lasts until the tab closes.
  }
}

/** A series on a site, as positions name it. */
export type SiteSeriesRef = Pick<
  SitePosition,
  "server" | "extensionId" | "seriesId" | "seriesTitle" | "coverUrl" | "direction"
>

/** A chapter to mark: the id of every release of it, and its title. */
export type MarkedChapter = { ids: string[]; title: string }

function seriesKey(series: SiteSeriesRef) {
  return key(series.server, series.extensionId, series.seriesId)
}

/** How far through a chapter you are, in whichever release you read it, or undefined when it's new. */
export function chapterProgression(series: SiteSeriesRef, ids: string[]): number | undefined {
  const places = ids.flatMap((id) => {
    const place = chapterPosition(series.server, series.extensionId, id)
    return place ? [place.progression] : []
  })
  if (places.length > 0) return Math.max(...places)
  const marked = finished()[seriesKey(series)]
  return marked && ids.some((id) => marked.includes(id)) ? 1 : undefined
}

/**
 * Marks chapters, in reading order, as finished. `upTo` says that they're
 * all you've read of the series, so reading on starts after the last one.
 */
export function markFinished(series: SiteSeriesRef, chapters: MarkedChapter[], upTo: boolean) {
  const places = { ...positions() }
  const marked = new Set(finished()[seriesKey(series)])
  for (const chapter of chapters) {
    const opened = chapter.ids
      .map((id) => key(series.server, series.extensionId, id))
      .filter((id) => places[id])
    for (const id of opened) places[id] = { ...places[id]!, progression: 1 }
    if (opened.length === 0) marked.add(chapter.ids[0]!)
  }
  const last = chapters[chapters.length - 1]
  if (upTo && last) {
    const id = key(series.server, series.extensionId, last.ids[0]!)
    places[id] = {
      ...series,
      chapterId: last.ids[0]!,
      chapterTitle: last.title,
      locator: null,
      ...places[id],
      progression: 1,
      openedAt: new Date().toISOString(),
    }
  }
  write(storageKey, places)
  setPositions(places)
  const all = { ...finished(), [seriesKey(series)]: [...marked] }
  write(finishedKey, all)
  setFinished(all)
}

/** Clears your place in a chapter, so it reads as new. */
export function markUnread(series: SiteSeriesRef, ids: string[]) {
  const places = { ...positions() }
  for (const id of ids) delete places[key(series.server, series.extensionId, id)]
  write(storageKey, places)
  setPositions(places)
  const { [seriesKey(series)]: marked = [], ...others } = finished()
  const left = marked.filter((id) => !ids.includes(id))
  const all = left.length > 0 ? { ...others, [seriesKey(series)]: left } : others
  write(finishedKey, all)
  setFinished(all)
}

// Which end of a series its chapters are listed from, on this device.
const orderKey = "chek.siteChapterOrder"

export function savedOrder(): "asc" | "desc" {
  try {
    return localStorage.getItem(orderKey) === "desc" ? "desc" : "asc"
  } catch {
    return "asc"
  }
}

export function saveOrder(order: "asc" | "desc") {
  try {
    localStorage.setItem(orderKey, order)
  } catch {
    // Storage can be refused; the order lasts until the screen closes.
  }
}

/** The chapter of a series you opened last, if any. */
export function lastInSeries(
  server: string,
  extensionId: string,
  seriesId: string,
): SitePosition | undefined {
  return Object.values(positions())
    .filter((p) => p.server === server && p.extensionId === extensionId && p.seriesId === seriesId)
    .sort((a, b) => b.openedAt.localeCompare(a.openedAt))[0]
}

// A series whose last chapter you finished stays a while, so its next
// chapter is a tap away, then leaves.
const finishedFor = 14 * 24 * 60 * 60 * 1000

/** The chapter you were last in for each site series you're reading, newest first. */
export function continuingSiteSeries(): SitePosition[] {
  const latest = new Map<string, SitePosition>()
  for (const position of Object.values(positions())) {
    const series = `${position.server}\n${position.extensionId}\n${position.seriesId}`
    const before = latest.get(series)
    if (!before || before.openedAt < position.openedAt) latest.set(series, position)
  }
  return [...latest.values()]
    .filter(
      (position) =>
        position.progression < 1 || Date.now() - Date.parse(position.openedAt) < finishedFor,
    )
    .sort((a, b) => b.openedAt.localeCompare(a.openedAt))
}
