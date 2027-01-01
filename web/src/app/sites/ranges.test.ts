import { expect, test } from "bun:test"
import { chapterRanges, rangeStart } from "./ranges.ts"

test("a long series splits into stretches, and each starts where the order puts it", () => {
  const ranges = chapterRanges(250, 250)
  expect(ranges).toEqual([
    { first: 1, last: 100 },
    { first: 101, last: 200 },
    { first: 201, last: 250 },
  ])
  expect(ranges.map((range) => rangeStart(range, 250, "asc"))).toEqual([0, 100, 200])
  expect(ranges.map((range) => rangeStart(range, 250, "desc"))).toEqual([150, 50, 0])
})

test("a series with no stretches worth jumping to has none", () => {
  expect(chapterRanges(100, 100)).toEqual([])
  // Several releases a chapter, or a list the site pages itself.
  expect(chapterRanges(250, 90)).toEqual([])
  expect(chapterRanges(250, null)).toEqual([])
})
