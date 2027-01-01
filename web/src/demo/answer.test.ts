import { expect, test } from "bun:test"
import { type Catalog, answer } from "./answer.ts"

const chapter = (id: string) => ({ id })

const catalog = {
  sites: {
    comic: {
      listing: [],
      series: {},
      chapters: {
        strip: {
          items: [chapter("one"), chapter("two"), chapter("three"), chapter("four")],
          chapterCount: 4,
          preferredGroup: null,
        },
      },
      contents: { one: { pages: [] }, two: { pages: [] } },
    },
  },
} as unknown as Catalog

const backend = {
  catalog,
  positions: { all: () => ({}), save: () => {} },
  file: async () => new Response(null, { status: 404 }),
}

async function chapters(query = "") {
  const response = await answer(
    new Request(`https://demo.test/api/v1/me/extensions/comic/chapters?seriesId=strip${query}`),
    backend,
  )
  return (await response.json()) as { items: { id: string }[]; total: number; chapterCount: number }
}

test("lists only the chapters the snapshot kept", async () => {
  const page = await chapters()
  expect(page.items.map((item) => item.id)).toEqual(["one", "two"])
  expect(page.total).toBe(2)
  expect(page.chapterCount).toBe(2)
})

test("doesn't start over after a chapter it doesn't have", async () => {
  const response = await answer(
    new Request(
      "https://demo.test/api/v1/me/extensions/comic/chapters?seriesId=strip&after=three&limit=1",
    ),
    backend,
  )
  expect(response.status).toBe(404)
})

test("has nothing after the last chapter kept", async () => {
  expect((await chapters("&after=two&limit=1")).items).toEqual([])
  expect((await chapters("&after=two&order=desc&limit=1")).items.map((item) => item.id)).toEqual([
    "one",
  ])
})

test("says no scan left any file out, for the libraries it has", async () => {
  const withLibraries = {
    ...backend,
    catalog: { ...catalog, libraries: [{ id: 1 }] } as unknown as Catalog,
  }
  const ask = (id: number) =>
    answer(
      new Request(`https://demo.test/api/v1/libraries/${id}/scan/failures?limit=50`),
      withLibraries,
    )
  const known = await ask(1)
  expect(known.status).toBe(200)
  expect(await known.json()).toEqual({ items: [] })
  expect((await ask(2)).status).toBe(404)
})

test("finds what's either side of a book by its id, as the server does", async () => {
  const books = {
    ...backend,
    catalog: {
      seriesPublications: { 1: [7, 5, 9] },
      publications: { 5: { id: 5 }, 7: { id: 7 }, 9: { id: 9 } },
    } as unknown as Catalog,
  }
  const ids = async (query: string) => {
    const response = await answer(
      new Request(`https://demo.test/api/v1/series/1/publications${query}`),
      books,
    )
    const page = (await response.json()) as { items: { id: number }[]; nextCursor?: string }
    return [page.items.map((item) => item.id), page.nextCursor]
  }
  expect(await ids("?limit=2")).toEqual([[7, 5], "5"])
  expect(await ids("?limit=2&cursor=5")).toEqual([[9], undefined])
  expect(await ids("?limit=1&cursor=5&order=desc")).toEqual([[7], undefined])
  expect(await ids("?limit=1&cursor=7&order=desc")).toEqual([[], undefined])
})

test("sorts a library's series and starts them at a letter, as the server does", async () => {
  const series = ["7 Seas", "Ash", "Moss"].map((title, index) => ({
    id: index + 1,
    libraryId: 1,
    title,
  }))
  const library = {
    ...backend,
    catalog: {
      series,
      recent: [30, 20, 31],
      publications: Object.fromEntries(
        [10, 20, 30, 31].map((id) => [id, { id, series: { id: Math.floor(id / 10) } }]),
      ),
    } as unknown as Catalog,
    positions: {
      all: () => ({ 20: { revision: 1, locator: {}, device: null, updatedAt: "2027-01-01" } }),
      save: () => {},
    },
  } as unknown as Parameters<typeof answer>[1]
  const ask = async (path: string) => {
    const response = await answer(
      new Request(`https://demo.test/api/v1/libraries/1/series${path}`),
      library,
    )
    return ((await response.json()) as { items: ({ title: string } | string)[] }).items.map(
      (item) => (typeof item === "string" ? item : item.title),
    )
  }
  expect(await ask("/letters")).toEqual(["#", "A", "M"])
  expect(await ask("")).toEqual(["7 Seas", "Ash", "Moss"])
  expect(await ask("?from=M")).toEqual(["Moss"])
  expect(await ask("?sort=added")).toEqual(["Moss", "Ash", "7 Seas"])
  expect(await ask("?sort=read")).toEqual(["Ash", "7 Seas", "Moss"])
})
