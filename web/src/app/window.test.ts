import { expect, test } from "bun:test"
import { gridWindow } from "./window.ts"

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
