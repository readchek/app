import { expect, test } from "bun:test"
import { ApiError } from "../api.ts"
import type { Library } from "./api.ts"
import { isBook, moveError, overlapping, uploadPath } from "./words.ts"

const library = (id: number, path: string | null) => ({ id, path }) as Library

test("a folder another library reads is found, inside it or around it", () => {
  const all = [library(1, null), library(2, "/books/comics")]
  expect(overlapping(all, "/books/comics/")?.id).toBe(2)
  expect(overlapping(all, "/books")?.id).toBe(2)
  expect(overlapping(all, "/books/comics/Saga")?.id).toBe(2)
  expect(overlapping(all, "/books/comics-old")).toBeUndefined()
  expect(overlapping(all, "")).toBeUndefined()
})

test("a server that can't move a library says to update it", () => {
  expect(moveError(new ApiError("The server answered 422.", 422))).toContain("Update the server")
  const busy = new ApiError("The library is being scanned.", 409, "scan_in_progress")
  expect(moveError(busy)).toBe("The library is being scanned.")
})

test("an upload lands in the folder typed and the folders it was chosen with", () => {
  expect(uploadPath("", { name: "Saga 1.cbz" })).toBe("Saga 1.cbz")
  expect(uploadPath(" /Comics/ ", { name: "1.cbz", webkitRelativePath: "Saga/1.cbz" })).toBe(
    "Comics/Saga/1.cbz",
  )
})

test("only files Chek reads are sent", () => {
  expect(["a.CBZ", "b.fb2.zip", "c.azw3"].every(isBook)).toBe(true)
  expect(["cover.jpg", ".hidden.epub", "d.zip"].some(isBook)).toBe(false)
})
