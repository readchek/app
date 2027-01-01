import type { ChapterPage, RemoteChapter } from "./api.ts"

// Which chapters of a followed series are new, worked out as the iOS app's
// FollowStore does.

/** A chapter that turned up since you last looked at its series, and hasn't been opened. */
export type NewChapter = { ids: string[]; title: string; published: string | null }

/** What's known of a followed series' chapters. */
export type Checked = {
  /** How many releases the site listed when last looked at, or null before the first answer. */
  releases: number | null
  /** When the site last answered for it. */
  checkedAt: string
  /** Newest first. */
  unseen: NewChapter[]
}

/** Every release of a chapter. Read in any of them, the chapter is read. */
export function releaseIds(chapter: RemoteChapter): string[] {
  return [...new Set([chapter.id, ...chapter.releases.map((release) => release.id)])]
}

/** When a chapter's releases came out, in milliseconds, for those the site dates. */
function dates(chapter: RemoteChapter): number[] {
  return [chapter, ...chapter.releases]
    .map((release) => Date.parse(release.published ?? ""))
    .filter((date) => !Number.isNaN(date))
}

/** The chapters at the start of `items` whose releases all fit in `releases`. */
function newest(items: RemoteChapter[], releases: number): RemoteChapter[] {
  let left = releases
  const past = items.findIndex((chapter) => (left -= Math.max(chapter.releases.length, 1)) < 0)
  return past < 0 ? items : items.slice(0, past)
}

/**
 * What's known after `page`, the series' chapters newest first. Counts are
 * of releases, so a chapter is new only when all of its releases are: by
 * date when the site gives dates, since another group's take on an old
 * chapter isn't a new one, and otherwise by counting from the newest.
 */
export function afterCheck(
  before: Checked,
  page: Pick<ChapterPage, "items" | "total">,
  isRead: (ids: string[]) => boolean,
  name: (chapter: RemoteChapter) => string,
  now: string,
): Checked {
  const known = before.releases
  const dated = page.items.some((chapter) => dates(chapter).length > 0)
  if (known === null || page.total <= known) {
    return {
      ...before,
      checkedAt: now,
      // Once a site takes chapters down, the next new one counts from here.
      // Without dates only the count tells new from old, and one short
      // answer would make old chapters look new.
      releases: known === null || dated ? page.total : known,
    }
  }
  const since = Date.parse(before.checkedAt)
  const fresh = dated
    ? page.items.filter((chapter) => {
        const all = dates(chapter)
        return all.length > 0 && all.every((date) => date > since)
      })
    : newest(page.items, page.total - known)
  const waiting = new Set(before.unseen.flatMap((chapter) => chapter.ids))
  const found = fresh
    .map((chapter) => ({
      ids: releaseIds(chapter),
      title: name(chapter),
      published: chapter.published,
    }))
    .filter(({ ids }) => !ids.some((id) => waiting.has(id)) && !isRead(ids))
  return { releases: page.total, checkedAt: now, unseen: [...found, ...before.unseen] }
}
