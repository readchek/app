import { createSignal, onCleanup } from "solid-js"
import { type Locator, type Progress, ProgressConflict } from "../client.ts"

/** Where a reader keeps its place: the server for a publication, this browser for a site chapter. */
export type Positions = {
  /** Keeps a place. Throws `ProgressConflict` when another device saved since. */
  save(locator: Locator): Promise<void>
  /** Takes another device's saved place as the one to save over next. */
  prefer(other: Progress): void
}

// Positions are saved a moment after the page settles, so flipping
// through a book saves once rather than for every page passed.
const saveDelay = 800

/**
 * Keeps the reader's place as it moves, and on leaving. When another
 * device saved a place since, `conflict` holds it until the reader picks.
 */
export function createKeeper(positions: Positions, delay = saveDelay) {
  const [conflict, setConflict] = createSignal<Progress>()
  let pending: Locator | undefined
  let timer: ReturnType<typeof setTimeout> | undefined
  // One save at a time. Each save expects the revision the last one
  // answered with, so a second save sent alongside would expect a stale
  // one and conflict with this device's own place.
  let saving = false
  let again = false

  const save = async () => {
    clearTimeout(timer)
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
      await positions.save(locator)
    } catch (error) {
      if (error instanceof ProgressConflict) {
        // Another device read on. The reader picks which place to keep.
        pending ??= locator
        setConflict(error.current)
      }
      // Anything else, such as being offline, waits for the next page turn.
      else pending ??= locator
    } finally {
      saving = false
    }
    if (again) {
      again = false
      if (!conflict()) await save()
    }
  }

  const leave = () => void save()
  addEventListener("pagehide", leave)
  onCleanup(() => {
    removeEventListener("pagehide", leave)
    void save()
  })

  return {
    conflict,
    keep(locator: Locator) {
      pending = locator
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
      pending = undefined
      setConflict(undefined)
      return other
    },
  }
}
