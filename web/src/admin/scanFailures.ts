// What the libraries screens say about files a scan couldn't read. Kept
// apart from the component so it can be tested without a page.

import type { Library, ScanFailure, ScanFailurePage } from "./api.ts"
import { count } from "./util.ts"

/**
 * How many files the library's last scan left out. Servers from before
 * scans counted them send no number, which reads as none.
 */
export function failureCount(library: Pick<Library, "scan">): number {
  const failures = library.scan.failures
  return typeof failures === "number" && Number.isFinite(failures) && failures > 0
    ? Math.floor(failures)
    : 0
}

/** "3 files couldn't be read", or undefined when the scan read everything. */
export function failureLine(library: Pick<Library, "scan" | "kind">): string | undefined {
  const failures = failureCount(library)
  if (failures === 0) return undefined
  // A source library has no files of its own, only the books its server lists.
  return library.kind === "folder"
    ? `${count(failures, "file", "files")} couldn't be read`
    : `${count(failures, "book", "books")} couldn't be read`
}

/** The failures loaded so far, and where the next page starts, if there is one. */
export type LoadedFailures = { items: ScanFailure[]; nextCursor?: string }

/**
 * `loaded` with the next page after it. A page that repeats the cursor it
 * was asked with, or brings nothing, ends the list, so Show more can never
 * ask for the same page forever.
 */
export function withPage(
  loaded: LoadedFailures,
  page: ScanFailurePage,
  asked?: string,
): LoadedFailures {
  const more = page.nextCursor && page.nextCursor !== asked && page.items.length > 0
  return {
    items: [...loaded.items, ...page.items],
    nextCursor: more ? page.nextCursor : undefined,
  }
}

/** A path as its folder and file name, so a long one can keep its name in view. */
export function splitPath(path: string): { folder: string; name: string } {
  const at = path.lastIndexOf("/")
  return at < 0
    ? { folder: "", name: path }
    : { folder: path.slice(0, at + 1), name: path.slice(at + 1) }
}

/** The server's reason as a sentence. Its reasons are lowercase phrases, written to be embedded. */
export function reasonSentence(reason: string): string {
  const text = reason.trim()
  if (!text) return "Chek couldn't read this file."
  return text.charAt(0).toUpperCase() + text.slice(1) + (/[.!?]$/.test(text) ? "" : ".")
}
