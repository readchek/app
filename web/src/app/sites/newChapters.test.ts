import { expect, test } from "bun:test"
import type { RemoteChapter } from "./api.ts"
import { type Checked, afterCheck } from "./newChapters.ts"

const chapter = (id: string, ...published: (string | null)[]): RemoteChapter => {
  const releases = published.map((date, index) => ({
    id: index ? `${id}-${index}` : id,
    title: id,
    number: null,
    version: null,
    published: date,
    language: null,
    releaseGroup: null,
    official: false,
  }))
  return { ...releases[0]!, releases }
}
const before: Checked = { releases: 2, checkedAt: "2027-01-10T00:00:00Z", unseen: [] }
const check = (was: Checked, items: RemoteChapter[], total: number, read: string[] = []) =>
  afterCheck(
    was,
    { items, total },
    (ids) => ids.some((id) => read.includes(id)),
    (c) => c.title,
    "2027-01-20T00:00:00Z",
  )
const unseen = (known: Checked) => known.unseen.map((c) => c.ids[0])

test("with dates, a chapter is new when every release came out since the last check", () => {
  const items = [
    chapter("four", "2027-01-15"),
    // Another group's take on an old chapter.
    chapter("three", "2027-01-14", "2027-01-02"),
    chapter("two", "2027-01-01"),
  ]
  const known = check(before, items, 4)
  expect(unseen(known)).toEqual(["four"])
  expect(known.releases).toBe(4)
})

test("without dates, new chapters are counted from the newest", () => {
  const items = [chapter("four", null), chapter("three", null, null), chapter("two", null)]
  expect(unseen(check(before, items, 3))).toEqual(["four"])
  expect(unseen(check(before, items, 5))).toEqual(["four", "three"])
  expect(unseen(check({ ...before, releases: 0 }, items, 9))).toEqual(["four", "three", "two"])
})

test("chapters already read or already waiting aren't new again", () => {
  const items = [chapter("five", null), chapter("four", null), chapter("three", null)]
  const waiting = { ...before, unseen: [{ ids: ["four"], title: "four", published: null }] }
  expect(unseen(check(waiting, items, 5, ["five"]))).toEqual(["three", "four"])
})

test("a first answer, or a shorter list, finds nothing new", () => {
  const undated = [chapter("one", null)]
  expect(check({ ...before, releases: null }, undated, 1)).toMatchObject({
    releases: 1,
    unseen: [],
  })
  // One short answer without dates doesn't make old chapters new later.
  expect(check(before, undated, 1).releases).toBe(2)
  expect(check(before, [chapter("one", "2027-01-01")], 1).releases).toBe(1)
})
