import { expect, test } from "bun:test"
import { readOn } from "./next.ts"

const books = ["one", "two", "three"]
const pick = (finished: string[], complete = true) =>
  readOn(books, (book) => finished.includes(book), complete)

test("a series reads on after the last finished book", () => {
  expect(pick([])).toEqual({ book: "one", why: "start" })
  expect(pick(["one"])).toEqual({ book: "two", why: "next" })
  // One skipped on the way isn't gone back to.
  expect(pick(["two"])).toEqual({ book: "three", why: "next" })
})

test("a finished series starts again, once all of it is known", () => {
  expect(pick(books)).toEqual({ book: "one", why: "again" })
  expect(pick(books, false)).toBeUndefined()
  expect(readOn([], () => true, true)).toBeUndefined()
})
