import { expect, test } from "bun:test"
import { gridLayout, gridWindow } from "./window.ts"

test("draws the chunks near the screen and stands in for the rest", () => {
  // Ten chunks of 100 with gaps of 10, a screen of 200 and no margin,
  // scrolled so the screen starts at 330: inside chunk 3, up to chunk 4.
  const found = gridWindow(10, [], 100, 10, -330, 200, 0)
  expect(found).toEqual({ first: 3, last: 4, before: 320, after: 540 })
  // Spacers, drawn chunks and the gaps between them add up to the whole grid.
  const drawn = 2 * 100 + 10
  expect(found.before + 10 + drawn + 10 + found.after).toBe(10 * 100 + 9 * 10)
})

test("uses measured heights where it has them", () => {
  const found = gridWindow(4, [50, undefined, 300], 100, 10, -200, 100, 0)
  // Chunk 0 ends at 50, chunk 1 at 160, chunk 2 runs from 170 to 470.
  expect(found).toEqual({ first: 2, last: 2, before: 160, after: 100 })
})

test("draws everything that fits within the margin", () => {
  expect(gridWindow(3, [], 100, 10, 0, 200, 1000)).toEqual({
    first: 0,
    last: 2,
    before: 0,
    after: 0,
  })
})

test("keeps the nearest chunk when the grid is off the screen", () => {
  expect(gridWindow(5, [], 100, 0, 5000, 800, 0).first).toBe(0)
  expect(gridWindow(5, [], 100, 0, -5000, 800, 0)).toEqual({
    first: 4,
    last: 4,
    before: 400,
    after: 0,
  })
  expect(gridWindow(0, [], 100, 0, 0, 800, 0)).toEqual({ first: 0, last: 0, before: 0, after: 0 })
})

test("a layout without a kept chunk is the window and its two spacers", () => {
  expect(gridLayout(10, [], 100, 10, -330, 200, 0)).toEqual({
    runs: [[3, 4]],
    spacers: [320, 540],
  })
  expect(gridLayout(0, [], 100, 10, 0, 200, 0)).toEqual({ runs: [[0, 0]], spacers: [0, 0] })
})

test("keeps a chunk that is away from the screen, with a spacer on each side", () => {
  // The focused card is in chunk 0 and the screen shows chunks 3 and 4.
  const above = gridLayout(10, [], 100, 10, -330, 200, 0, 0)
  expect(above).toEqual({
    runs: [
      [0, 0],
      [3, 4],
    ],
    spacers: [0, 210, 540],
  })
  const below = gridLayout(10, [], 100, 10, -330, 200, 0, 8)
  expect(below).toEqual({
    runs: [
      [3, 4],
      [8, 8],
    ],
    spacers: [320, 320, 100],
  })
  // Drawn chunks, spacers and the gaps between them add up to the whole grid either way.
  const whole = 10 * 100 + 9 * 10
  expect(100 + 10 + 210 + 10 + 210 + 10 + 540).toBe(whole)
  expect(320 + 10 + 210 + 10 + 320 + 10 + 100 + 10 + 100).toBe(whole)
})

test("a kept chunk inside or beside the window adds no second run", () => {
  expect(gridLayout(10, [], 100, 10, -330, 200, 0, 4).runs).toEqual([[3, 4]])
  expect(gridLayout(10, [], 100, 10, -330, 200, 0, 2)).toEqual({
    runs: [[2, 4]],
    spacers: [210, 540],
  })
  expect(gridLayout(10, [], 100, 10, -330, 200, 0, 5)).toEqual({
    runs: [[3, 5]],
    spacers: [320, 430],
  })
  // A chunk that isn't in the grid any more is ignored.
  expect(gridLayout(10, [], 100, 10, -330, 200, 0, 12).runs).toEqual([[3, 4]])
})
