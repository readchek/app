import { ApiError } from "../../api.ts"
import type { Locator } from "../client.ts"

/** Whether two locators name the same place. */
export function samePlace(a: Locator | null | undefined, b: Locator | null | undefined): boolean {
  if (!a || !b) return false
  const near = (x?: number, y?: number) =>
    x === y || (x !== undefined && y !== undefined && Math.abs(x - y) < 1e-9)
  return (
    a.href === b.href &&
    a.locations?.position === b.locations?.position &&
    near(a.locations?.progression, b.locations?.progression) &&
    near(a.locations?.totalProgression, b.locations?.totalProgression) &&
    (a.locations?.fragments ?? []).join() === (b.locations?.fragments ?? []).join()
  )
}

/** Whether a failed save can never succeed as it is, so asking again is no use. */
export function isRefusedForGood(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    error.status >= 400 &&
    error.status < 500 &&
    ![401, 408, 409, 429].includes(error.status)
  )
}

/** A page of a book as its reader reports it: the part of the book, and the page of how many in it. */
export type ShownPage = { resource: number; page: number; pageCount: number }

/**
 * Whether a book's reader turned to the page it reports, rather than the
 * page being laid out again under it. Opening a book, a new window width
 * and a new text size all report the page that holds the place, which
 * starts before the place itself. Keeping that would move the place back
 * on every device, without a page being read.
 */
export function turned(from: ShownPage | undefined, to: ShownPage): boolean {
  if (!from) return false
  if (from.resource !== to.resource) return true
  return from.pageCount === to.pageCount && from.page !== to.page
}

/**
 * Whether the page a comic's place is on is among those on screen, so
 * there's no new place to keep. A place kept on a phone can be the second
 * page of a spread on a wider screen, and the spread's first page isn't a
 * newer place.
 */
export function stillShows(pages: readonly number[], kept: number | undefined): boolean {
  return kept !== undefined && pages.includes(kept)
}
