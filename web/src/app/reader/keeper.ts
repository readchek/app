import { createSignal, onCleanup } from "solid-js"
import { type Locator, type Progress, ProgressConflict } from "../client.ts"
import { isRefusedForGood, samePlace } from "./places.ts"

/** Where a reader keeps its place: the server for a publication, this browser for a site chapter. */
export type Positions = {
  /**
   * Keeps a place. Throws `ProgressConflict` when another device saved
   * since. `leaving` is set when the page is going away, so the save has to
   * outlive it.
   */
  save(locator: Locator, leaving?: boolean): Promise<void>
  /** Takes another device's saved place as the one to save over next. */
  prefer(other: Progress): void
  /** Hears of every place as it's reached, before any save, so one can't be lost with the tab. */
  note?(locator: Locator): void
  /** Drops the place noted here, when the reader goes to another device's instead. */
  forget?(): void
  /** A place left unsent last time, to send as the reader opens. */
  waiting?: Locator
}

// Positions are saved a moment after the page settles, so flipping
// through a book saves once rather than for every page passed.
const saveDelay = 800

// A save that couldn't reach the server goes again after this long, then
// twice as long each time up to the longest, so a place read on a bad
// connection is kept without another page turn.
const firstRetry = 5_000
const longestRetry = 60_000

/**
 * Keeps the reader's place as it moves, and on leaving. When another
 * device saved a place since, `conflict` holds it until the reader picks.
 */
export function createKeeper(positions: Positions, delay = saveDelay, retryDelay = firstRetry) {
  const [conflict, setConflict] = createSignal<Progress>()
  let pending: Locator | undefined = positions.waiting
  let timer: ReturnType<typeof setTimeout> | undefined
  let retry: ReturnType<typeof setTimeout> | undefined
  let nextRetry = retryDelay
  // One save at a time. Each save expects the revision the last one
  // answered with, so a second save sent alongside would expect a stale
  // one and conflict with this device's own place.
  let saving = false
  let again = false
  let closed = false

  const save = async (leaving = false) => {
    clearTimeout(timer)
    clearTimeout(retry)
    if (saving) {
      // The newest place goes once the save in flight has answered.
      again = true
      return
    }
    const locator = pending
    pending = undefined
    if (!locator) return
    saving = true
    try {
      await positions.save(locator, leaving)
      nextRetry = retryDelay
    } catch (error) {
      if (error instanceof ProgressConflict) {
        if (samePlace(locator, error.current.locator)) {
          // The server already has this very place: an earlier save of it
          // was kept and its answer lost. Nothing to choose between.
          positions.prefer(error.current)
        } else if (!error.current.locator) {
          // The server has no place at all, such as after being restored
          // from a backup. This device's goes over nothing.
          positions.prefer(error.current)
          pending ??= locator
          again = true
        } else {
          // Another device read on. The reader picks which place to keep.
          pending ??= locator
          setConflict(error.current)
        }
      } else if (isRefusedForGood(error)) {
        // The server will never take this save, such as for a book that
        // was removed. Sending it again would only repeat the answer.
      } else {
        // Offline, or the server is down or restarting: the place waits
        // and goes again shortly, or with the next page turn.
        pending ??= locator
        // Once the reader has closed, what's waiting is sent by the app
        // when it next opens, or by this book's next reader.
        if (!closed) retry = setTimeout(() => void save(), nextRetry)
        nextRetry = Math.min(nextRetry * 2, longestRetry)
      }
    } finally {
      saving = false
    }
    if (again) {
      again = false
      if (!conflict()) await save()
    }
  }

  const leave = () => void save(true)
  // Back on the network: what was waiting goes now, not at the next retry.
  const online = () => {
    if (pending && !conflict()) void save()
  }
  addEventListener("pagehide", leave)
  addEventListener("online", online)
  onCleanup(() => {
    removeEventListener("pagehide", leave)
    removeEventListener("online", online)
    closed = true
    void save()
  })
  if (pending) timer = setTimeout(() => void save(), 0)

  return {
    conflict,
    keep(locator: Locator) {
      pending = locator
      positions.note?.(locator)
      clearTimeout(timer)
      if (!conflict()) timer = setTimeout(() => void save(), delay)
    },
    /** Keeps this device's place, saving it over the other device's. */
    keepMine() {
      const other = conflict()
      if (!other) return
      positions.prefer(other)
      setConflict(undefined)
      void save()
    },
    /** Takes the other device's place; the reader goes there. */
    takeTheirs(): Progress | undefined {
      const other = conflict()
      if (!other) return undefined
      positions.prefer(other)
      positions.forget?.()
      pending = undefined
      setConflict(undefined)
      return other
    },
  }
}
