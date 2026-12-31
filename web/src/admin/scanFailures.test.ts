import { expect, test } from "bun:test"
import type { Library } from "./api.ts"
import { failureCount, failureLine, reasonSentence, splitPath, withPage } from "./scanFailures.ts"

const library = (failures: unknown, kind: Library["kind"] = "folder") =>
  ({
    kind,
    scan: { status: "idle", error: null, finishedAt: null, failures },
  }) as Pick<Library, "scan" | "kind">

test("a server that doesn't count failures reads as none", () => {
  const old = { kind: "folder", scan: { status: "idle", error: null, finishedAt: null } } as const
  expect(failureCount(old)).toBe(0)
  expect(failureLine(old)).toBeUndefined()
})

test("a count that isn't a positive number reads as none", () => {
  for (const odd of [0, -2, null, "3", Number.NaN, Number.POSITIVE_INFINITY]) {
    expect(failureCount(library(odd))).toBe(0)
  }
})

test("says how many files a folder's scan left out", () => {
  expect(failureLine(library(1))).toBe("1 file couldn't be read")
  expect(failureLine(library(3))).toBe("3 files couldn't be read")
})

test("calls them books for a library read from another server", () => {
  expect(failureLine(library(1, "source"))).toBe("1 book couldn't be read")
  expect(failureLine(library(2, "source"))).toBe("2 books couldn't be read")
})

test("adds each page after the ones before it", () => {
  const first = withPage({ items: [] }, { items: [{ path: "a", reason: "r" }], nextCursor: "1" })
  expect(first).toEqual({ items: [{ path: "a", reason: "r" }], nextCursor: "1" })
  const second = withPage(first, { items: [{ path: "b", reason: "r" }] }, "1")
  expect(second.items.map((item) => item.path)).toEqual(["a", "b"])
  expect(second.nextCursor).toBeUndefined()
})

test("a page that can't lead anywhere new ends the list", () => {
  const loaded = { items: [{ path: "a", reason: "r" }], nextCursor: "1" }
  // The same cursor again would ask for the same page forever.
  expect(
    withPage(loaded, { items: [{ path: "b", reason: "r" }], nextCursor: "1" }, "1").nextCursor,
  ).toBeUndefined()
  expect(withPage(loaded, { items: [], nextCursor: "2" }, "1").nextCursor).toBeUndefined()
})

test("splits a path into its folder and its name", () => {
  expect(splitPath("Comics/Saga/Saga 001.cbz")).toEqual({
    folder: "Comics/Saga/",
    name: "Saga 001.cbz",
  })
  expect(splitPath("book.epub")).toEqual({ folder: "", name: "book.epub" })
})

test("writes the server's reason as a sentence", () => {
  expect(reasonSentence("invalid archive: Could not find EOCD")).toBe(
    "Invalid archive: Could not find EOCD.",
  )
  expect(reasonSentence("Already a sentence.")).toBe("Already a sentence.")
  expect(reasonSentence("  ")).toBe("Chek couldn't read this file.")
})
