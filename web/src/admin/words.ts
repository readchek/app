// Sentences the admin panel builds, kept apart from its screens so they can be tested.

import { ApiError } from "../api.ts"
import { message } from "../lib/message.ts"
import type { Library, LibraryContents } from "./api.ts"
import { count } from "./util.ts"

/**
 * The server's answer to a folder it can't open, said for someone who
 * typed the path as their own computer sees it: the commonest first
 * mistake with Docker, where the server only sees what's mounted.
 */
export function folderError(text: string, path: string): string {
  if (!/no such file or directory/i.test(text)) return text
  return `Chek can't find ${path} on the server. Enter the folder as the server sees it, or choose it with Browse. With Docker, that's the path inside the container, such as /library, not the path on your computer.`
}

/** "1 book in 1 series", "more than 4,200 books in 1,000 series". */
export function found(contents: LibraryContents): string {
  return `${contents.more ? "more than " : ""}${count(contents.books, "book", "books")} in ${count(contents.series, "series", "series")}`
}

/** A folder library that reads the same files as `path`: that folder, one inside it or one around it. */
export function overlapping(
  libraries: Library[],
  path: string,
  except?: number,
): Library | undefined {
  const whole = (folder: string) => `${folder.trim().replace(/\/+$/, "")}/`
  if (!path.trim().startsWith("/")) return undefined
  return libraries.find(
    (one) =>
      one.id !== except &&
      one.path &&
      (whole(one.path).startsWith(whole(path)) || whole(path).startsWith(whole(one.path))),
  )
}

/**
 * Why a library couldn't be moved. Servers up to 0.7.0 refuse a field they
 * don't know in plain text, so their answer has no code and nothing to show.
 */
export function moveError(error: unknown): string {
  const old = error instanceof ApiError && !error.code && [400, 422].includes(error.status)
  return old
    ? "This Chek server is too old to change that. Update the server, then try again."
    : message(error)
}

const bookFile = /\.(epub|pdf|cbz|cbr|cb7|cbt|mobi|azw3?|prc|fb2|fb2\.zip|fbz|txt|md)$/i

/** Whether Chek can read a file, going by its name. */
export function isBook(name: string): boolean {
  return bookFile.test(name) && !name.startsWith(".")
}

/**
 * Where an uploaded file goes in the library: in the folder typed, if any,
 * and in the folders it was chosen with.
 */
export function uploadPath(folder: string, file: { name: string; webkitRelativePath?: string }) {
  const parts = `${folder}/${file.webkitRelativePath || file.name}`.split("/")
  return parts
    .map((part) => part.trim())
    .filter(Boolean)
    .join("/")
}

/** Whether a server's address means the computer it's typed on, so it's no use to anyone else. */
export function onlyHere(server: string): boolean {
  return /^(localhost|127\.[\d.]+|\[::1\])$/.test(new URL(server).hostname)
}
