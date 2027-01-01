import { expect, test } from "bun:test"
import { ArrivingFile } from "./files.ts"

const size = 1_000_000
const bytes = Uint8Array.from({ length: size }, (_, index) => (index * 7) % 251)
const contents = async (blob: Blob) => new Uint8Array(await blob.arrayBuffer())

/** A download that's fed by hand, and the parts asked for beside it. */
function arriving(answer: (start: number, end: number) => Promise<Blob>) {
  const asked: [number, number][] = []
  const kept: Blob[] = []
  let feed!: ReadableStreamDefaultController<Uint8Array<ArrayBuffer>>
  const body = new ReadableStream<Uint8Array<ArrayBuffer>>({ start: (c) => void (feed = c) })
  const file = new ArrivingFile(
    size,
    "application/epub+zip",
    body,
    (start, end) => {
      asked.push([start, end])
      return answer(start, end)
    },
    (whole) => kept.push(whole),
  )
  return { file, feed, asked, kept }
}

const sendPart = async (start: number, end: number) => new Blob([bytes.slice(start, end)])
const refuse = () => Promise.reject(new TypeError("Failed to fetch"))

test("a part far ahead of the download is asked for once", async () => {
  const { file, asked } = arriving(sendPart)
  expect(await contents(await file.read(900_000, size))).toEqual(bytes.slice(900_000))
  expect(await contents(await file.read(950_000, 960_000))).toEqual(bytes.slice(950_000, 960_000))
  expect(asked).toEqual([[900_000, size]])
})

test("what has arrived is read without asking, across its pieces", async () => {
  const { file, feed, asked, kept } = arriving(sendPart)
  for (let at = 0; at < size; at += 300_000) feed.enqueue(bytes.slice(at, at + 300_000))
  expect(await contents(await file.read(299_990, 600_010))).toEqual(bytes.slice(299_990, 600_010))
  feed.close()
  expect(await contents(await file.whole)).toEqual(bytes)
  expect(await contents(await file.read(5, 999_999))).toEqual(bytes.slice(5, 999_999))
  expect(asked.length).toBeLessThanOrEqual(1)
  expect(kept.length).toBe(1)
})

test("a server that sends no parts makes the reader wait, and isn't asked again", async () => {
  const { file, feed, asked } = arriving(refuse)
  const end = file.read(900_000, size)
  await Bun.sleep(1)
  const middle = file.read(500_000, 600_000)
  feed.enqueue(bytes)
  feed.close()
  expect(await contents(await end)).toEqual(bytes.slice(900_000))
  expect(await contents(await middle)).toEqual(bytes.slice(500_000, 600_000))
  expect(asked.length).toBe(1)
})

test("when the download breaks off, parts are still asked for", async () => {
  const { file, feed, asked, kept } = arriving(sendPart)
  feed.error(new TypeError("network error"))
  expect(file.whole).rejects.toThrow("Couldn't reach your Chek server")
  expect(await contents(await file.read(10, 20))).toEqual(bytes.slice(10, 20))
  expect(asked).toEqual([[10, 20]])
  expect(kept).toEqual([])
})

test("a broken download and no parts says the server couldn't be reached", async () => {
  const { file, feed } = arriving(refuse)
  const read = file.read(900_000, size)
  feed.error(new TypeError("network error"))
  expect(read).rejects.toThrow("Couldn't reach your Chek server")
})
