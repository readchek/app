import type { ChapterOrder } from "./api.ts"

/** Chapters asked for at once, and how many a jump into a long series covers. */
export const chapterPageSize = 100

/** A stretch of a series' chapters, counted from 1 in reading order. */
export type ChapterRange = { first: number; last: number }

/**
 * A long series in stretches of a page, for jumping straight to one. Only
 * when each chapter has one release: positions count releases, so the
 * stretches would otherwise carry numbers no chapter has.
 */
export function chapterRanges(total: number, chapterCount: number | null): ChapterRange[] {
  if (chapterCount !== total || total <= chapterPageSize) return []
  return Array.from({ length: Math.ceil(total / chapterPageSize) }, (_, index) => ({
    first: index * chapterPageSize + 1,
    last: Math.min((index + 1) * chapterPageSize, total),
  }))
}

/** Where a stretch starts in a list in `order`. */
export function rangeStart(range: ChapterRange, total: number, order: ChapterOrder): number {
  return order === "asc" ? range.first - 1 : total - range.last
}
