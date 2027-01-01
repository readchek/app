/**
 * Where a series picks up when none of its books is partway read: the one
 * after the last finished, or the first. `complete` says whether `books` is
 * the whole series; undefined means the answer is further down it.
 */
export function readOn<Book>(
  books: Book[],
  isFinished: (book: Book) => boolean,
  complete: boolean,
): { book: Book; why: "start" | "next" | "again" } | undefined {
  const first = books[0]
  if (!first) return undefined
  const last = books.findLastIndex(isFinished)
  if (last < 0) return { book: first, why: "start" }
  const after = books[last + 1]
  if (after) return { book: after, why: "next" }
  return complete ? { book: first, why: "again" } : undefined
}
