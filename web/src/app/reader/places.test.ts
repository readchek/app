import { expect, test } from "bun:test"

// The client listens on window for other tabs signing in, as it loads.
;(globalThis as { window?: unknown }).window ??= globalThis
const { stillShows } = await import("./places.ts")

test("a spread that holds the kept page is no new place", () => {
  expect(stillShows([36, 37], 37)).toBe(true)
  expect(stillShows([37], 37)).toBe(true)
  expect(stillShows([38, 39], 37)).toBe(false)
  // Nothing kept yet: the first page shown is the place.
  expect(stillShows([0], undefined)).toBe(false)
})
