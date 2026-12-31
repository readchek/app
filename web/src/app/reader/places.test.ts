import { expect, test } from "bun:test"

// The client listens on window for other tabs signing in, as it loads.
;(globalThis as { window?: unknown }).window ??= globalThis
const { stillShows, turned } = await import("./places.ts")

const page = (resource: number, page: number, pageCount: number) => ({
  resource,
  page,
  pageCount,
})

test("the page a book opens at is not a turn", () => {
  expect(turned(undefined, page(2, 7, 12))).toBe(false)
})

test("a page laid out again under the reader is not a turn", () => {
  // A wider window, then larger text: the same place, on another page of another count.
  expect(turned(page(2, 7, 12), page(2, 3, 6))).toBe(false)
  expect(turned(page(2, 3, 6), page(2, 11, 21))).toBe(false)
  expect(turned(page(2, 7, 12), page(2, 7, 12))).toBe(false)
})

test("the next page, and another part of the book, are turns", () => {
  expect(turned(page(2, 7, 12), page(2, 8, 12))).toBe(true)
  expect(turned(page(2, 7, 12), page(2, 6, 12))).toBe(true)
  expect(turned(page(2, 11, 12), page(3, 0, 9))).toBe(true)
  // Chapters can have as many pages as each other.
  expect(turned(page(2, 0, 12), page(5, 0, 12))).toBe(true)
})

test("a spread that holds the kept page is no new place", () => {
  expect(stillShows([36, 37], 37)).toBe(true)
  expect(stillShows([37], 37)).toBe(true)
  expect(stillShows([38, 39], 37)).toBe(false)
  // Nothing kept yet: the first page shown is the place.
  expect(stillShows([0], undefined)).toBe(false)
})
