// Sentences the admin panel builds, kept apart from its screens so they can be tested.

import type { LibraryContents } from "./api.ts"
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
