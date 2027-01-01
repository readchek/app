import { createSignal } from "solid-js"
import { type Account, accountKey } from "../accounts.ts"
import { type RemoteSeries, siteChapters } from "./api.ts"
import { type Checked, afterCheck } from "./newChapters.ts"
import { type SiteSeriesRef, chapterProgression } from "./positions.ts"
import { chapterTitle } from "./titles.ts"

// The site series you follow. This browser keeps them and looks for their
// new chapters, as the phone apps do on the device, so following needs
// nothing of the server.

/** A series you follow, with what it had when last looked at. */
export type SiteFollow = SiteSeriesRef & Checked & { followedAt: string }

const storageKey = "chek.siteFollows"

function stored(): SiteFollow[] {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(storageKey) ?? "[]")
    return Array.isArray(value) ? (value as SiteFollow[]) : []
  } catch {
    return []
  }
}

const [list, setList] = createSignal(stored())

// What another tab follows or has seen counts here too.
window.addEventListener("storage", (event) => {
  if (event.key === storageKey) setList(stored())
})

function save(next: SiteFollow[]) {
  try {
    localStorage.setItem(storageKey, JSON.stringify(next))
  } catch {
    // Storage can be refused; the follows last until the tab closes.
  }
  setList(next)
}

const isSame = (a: SiteSeriesRef, b: SiteSeriesRef) =>
  a.server === b.server && a.extensionId === b.extensionId && a.seriesId === b.seriesId

function change(series: SiteSeriesRef, to: (follow: SiteFollow) => SiteFollow) {
  if (list().some((item) => isSame(item, series)))
    save(list().map((item) => (isSame(item, series) ? to(item) : item)))
}

/** The series followed on `accounts`, those with the most new chapters first and then the latest followed. */
export function follows(accounts: Account[]): { follow: SiteFollow; account: Account }[] {
  return list()
    .flatMap((follow) => {
      const account = accounts.find((item) => accountKey(item) === follow.server)
      return account ? [{ follow, account }] : []
    })
    .sort(
      (a, b) =>
        b.follow.unseen.length - a.follow.unseen.length ||
        b.follow.followedAt.localeCompare(a.follow.followedAt),
    )
}

export function followed(series: SiteSeriesRef): SiteFollow | undefined {
  return list().find((item) => isSame(item, series))
}

/** Follows a series that lists `releases` now, so only later ones are new. */
export function follow(series: SiteSeriesRef, releases: number | null) {
  if (followed(series)) return
  const now = new Date().toISOString()
  save([...list(), { ...series, releases, checkedAt: now, followedAt: now, unseen: [] }])
}

export function unfollow(series: SiteSeriesRef) {
  save(list().filter((item) => !isSame(item, series)))
}

/** Notes that you've seen the series' chapters, `releases` of them, so none are new. */
export function sawSeries(series: SiteSeriesRef, releases: number) {
  change(series, (item) => ({
    ...item,
    ...series,
    releases,
    checkedAt: new Date().toISOString(),
    unseen: [],
  }))
}

/** Notes that you've opened a chapter, so it isn't new. */
export function sawChapter(series: SiteSeriesRef, chapterId: string) {
  if (!followed(series)?.unseen.some((chapter) => chapter.ids.includes(chapterId))) return
  change(series, (item) => ({
    ...item,
    unseen: item.unseen.filter((chapter) => !chapter.ids.includes(chapterId)),
  }))
}

/** Clears what's new in every series followed on `accounts`. */
export function sawAll(accounts: Account[]) {
  const keys = new Set(accounts.map(accountKey))
  save(list().map((item) => (keys.has(item.server) ? { ...item, unseen: [] } : item)))
}

/** A site's series as this browser names it, for its places and follows. */
export function seriesRef(
  account: Account,
  extensionId: string,
  series: RemoteSeries,
): SiteSeriesRef {
  return {
    server: accountKey(account),
    extensionId,
    seriesId: series.id,
    seriesTitle: series.title,
    coverUrl: series.coverUrl,
    direction: series.readingDirection === "ttb" ? null : series.readingDirection,
  }
}

const checkEvery = 15 * 60 * 1000
const pageSize = 50
const mostAsked = 200
// When each series was last asked about, answered or not, so a site that's
// down isn't asked again on every visit to Reading Now.
const asked = new Map<string, number>()

const [checking, setChecking] = createSignal(false)
/** Whether new chapters are being looked for. */
export { checking }

/**
 * Asks each followed series' site for its newest chapters. Ones asked
 * lately are skipped unless `force`, since each is a request to the site.
 * Resolves with how many series couldn't be checked.
 */
export async function checkFollows(accounts: Account[], force = false): Promise<number> {
  if (checking()) return 0
  setChecking(true)
  let failed = 0
  try {
    // One at a time, which is gentle on a site with many of them.
    for (const { follow, account } of follows(accounts)) {
      const key = `${follow.server}\n${follow.extensionId}\n${follow.seriesId}`
      const last = Math.max(asked.get(key) ?? 0, Date.parse(follow.checkedAt))
      if (!force && follow.releases !== null && Date.now() - last < checkEvery) continue
      asked.set(key, Date.now())
      const newest = (limit: number) =>
        siteChapters(account, follow.extensionId, {
          seriesId: follow.seriesId,
          order: "desc",
          limit,
        })
      try {
        let page = await newest(pageSize)
        const added = page.total - (follow.releases ?? page.total)
        if (added > page.items.length && page.nextOffset !== null)
          page = await newest(Math.min(added, mostAsked))
        // Applied to the follow as it is now: you may have opened the
        // series, or stopped following it, while its site was answering.
        change(follow, (item) => ({
          ...item,
          ...afterCheck(
            item,
            page,
            (ids) => chapterProgression(item, ids) !== undefined,
            chapterTitle,
            new Date().toISOString(),
          ),
        }))
      } catch {
        failed++
      }
    }
  } finally {
    setChecking(false)
  }
  return failed
}

/** How many new chapters a followed series has, for under its cover. */
export function newCount(follow: SiteFollow): string | undefined {
  const count = follow.unseen.length
  if (count === 0) return undefined
  return count === 1 ? "1 new chapter" : `${count} new chapters`
}
