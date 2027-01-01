// Saying a book is finished, or unread, without opening it.

import { ApiError } from "../../api.ts"
import type { Account } from "../accounts.ts"
import {
  type Locator,
  type Progress,
  ProgressConflict,
  finishPublication,
  finishSeries,
  forgetProgress,
  forgetSeriesProgress,
  progress,
  saveProgress,
} from "../client.ts"
import { notePlace, placeOf } from "../known.ts"
import { dropUnsent } from "../reader/unsent.ts"

export type Mark = "finished" | "unread"

export const isFinished = (place: Progress | undefined) =>
  (place?.locator?.locations?.totalProgression ?? 0) >= 1

/** A place at its book's end, as the server makes one: where it was, or nowhere in particular. */
function atEnd(locator: Locator | null | undefined): Locator {
  return {
    ...(locator ?? { href: "end", type: "text/plain" }),
    locations: { ...locator?.locations, totalProgression: 1 },
  }
}

// Servers up to 0.7.0 have no such address. The book or series itself was
// just shown, so it's the address that's missing.
const isTooOld = (error: unknown) => error instanceof ApiError && [404, 405].includes(error.status)

const tooOld = new Error("This library can't do that yet. Its administrator needs to update Chek.")

/** Marks one book. */
export async function markBook(account: Account, id: number, mark: Mark): Promise<void> {
  try {
    await (mark === "finished" ? finishPublication : forgetProgress)(account, id)
  } catch (error) {
    if (!isTooOld(error)) throw error
    if (mark === "unread") throw tooOld
    await finishByPlace(account, id)
  }
  // Else the place it was left at would be sent over the mark.
  dropUnsent(account, id)
}

/** Marks a book finished on an older server, by saving a place at its end. */
async function finishByPlace(account: Account, id: number) {
  const current = await progress(account, id)
  try {
    await saveProgress(account, id, current.revision, atEnd(current.locator))
  } catch (error) {
    if (!(error instanceof ProgressConflict)) throw error
    await saveProgress(account, id, error.current.revision, atEnd(error.current.locator))
  }
}

/** Marks every book in a series. `shown` are the ones a list shows, whose places change with it. */
export async function markSeries(
  account: Account,
  id: number,
  shown: number[],
  mark: Mark,
): Promise<void> {
  try {
    await (mark === "finished" ? finishSeries : forgetSeriesProgress)(account, id)
  } catch (error) {
    throw isTooOld(error) ? tooOld : error
  }
  for (const book of shown) {
    dropUnsent(account, book)
    const place = placeOf(account, book)
    if (mark === "finished" ? isFinished(place) : !place?.locator) continue
    // What the server did to it. Its own answer, when next asked, is at least as new.
    notePlace(account, book, {
      revision: (place?.revision ?? 0) + 1,
      locator: mark === "finished" ? atEnd(place?.locator) : null,
      device: null,
      updatedAt: null,
    })
  }
}
