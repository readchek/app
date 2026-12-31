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
