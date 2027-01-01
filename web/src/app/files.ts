// Books are read from their file, downloaded whole with the account's token
// and kept in the Cache API, so opening a book again doesn't download it
// again. The server's CORS doesn't let the browser revalidate, so a kept
// file is used for a while and then fetched fresh.

import type { ByteSource } from "@readchek/reader"
import { ApiError } from "../api.ts"
import type { Account } from "./accounts.ts"

const cacheName = "chek-files-1"
// Files change rarely: a fixed edition, or a new scan of one.
const freshFor = 3 * 24 * 60 * 60 * 1000
const storedAt = "x-chek-stored-at"

/**
 * A file from the account's server, by its API path, kept for next time. It
 * can be read while it's still downloading, unless it's already here or the
 * server doesn't say how long it is.
 */
export async function openFile(account: Account, path: string): Promise<Blob | ArrivingFile> {
  const answer = await ask(account, path)
  if (answer instanceof Blob) return answer
  const size = Number(answer.headers.get("Content-Length"))
  if (!size || !answer.body || answer.headers.has("Content-Encoding")) {
    return keep(account, path, await answer.blob())
  }
  const type = answer.headers.get("Content-Type") ?? ""
  return new ArrivingFile(size, type, answer.body, requestPart(account, path), (file) =>
    keep(account, path, file),
  )
}

/** Saves a file from the account's server to the person's own downloads, as `name`. */
export async function saveFile(account: Account, path: string, name: string) {
  const answer = await ask(account, path)
  // Not kept here as well: it's theirs now, and a comic can be huge.
  const file = answer instanceof Blob ? answer : await answer.blob().catch(() => undefined)
  if (!file) throw unreachable()
  const link = document.createElement("a")
  link.href = URL.createObjectURL(file)
  link.download = name
  link.click()
  // Browsers that ask where to save it read the address only after that.
  setTimeout(() => URL.revokeObjectURL(link.href), 10 * 60 * 1000)
}

/** The kept copy of a file, or the server's answer with a new one. */
async function ask(account: Account, path: string): Promise<Blob | Response> {
  const url = `${account.server}${path}`
  const cached = await (await openCache())?.match(url)
  if (cached && Date.now() - Number(cached.headers.get(storedAt)) < freshFor) {
    return cached.blob()
  }
  let response: Response
  try {
    response = await fetch(url, {
      headers: { Authorization: `Bearer ${account.token}` },
    })
  } catch {
    if (cached) return cached.blob()
    throw unreachable()
  }
  if (!response.ok) {
    if (cached) return cached.blob()
    throw new ApiError(
      response.status === 404
        ? "The server no longer has this book's file."
        : `The server answered ${response.status} for this book's file.`,
      response.status,
    )
  }
  return response
}

const openCache = async () =>
  typeof caches === "undefined" ? undefined : caches.open(cacheName).catch(() => undefined)

const unreachable = () => new ApiError("Couldn't reach your Chek server. Check your connection.", 0)

/** Keeps a downloaded file for next time. */
function keep(account: Account, path: string, file: Blob): Blob {
  const headers = new Headers({
    "Content-Type": file.type,
    [storedAt]: String(Date.now()),
  })
  void openCache()
    .then((cache) => cache?.put(`${account.server}${path}`, new Response(file, { headers })))
    .catch(() => {})
  return file
}

/** Asks for one part of a file. Rejects when the server sends anything but that part. */
const requestPart =
  (account: Account, path: string) =>
  async (start: number, end: number, signal: AbortSignal): Promise<Blob> => {
    const response = await fetch(`${account.server}${path}`, {
      signal,
      // Without this, a browser may answer from a copy of an older edition.
      cache: "no-store",
      headers: {
        Authorization: `Bearer ${account.token}`,
        Range: `bytes=${start}-${end - 1}`,
      },
    })
    if (response.status !== 206) {
      // It may be the whole file, which is on its way already.
      await response.body?.cancel()
      throw new Error(`The server answered ${response.status} for a part of the file.`)
    }
    const part = await response.blob()
    if (part.size !== end - start) throw new Error("The server didn't send the part asked for.")
    return part
  }

// How far ahead of the download a part may be and still be waited for.
// Asking for it would take about as long.
const nearby = 256 * 1024

/**
 * A file that's still downloading. What has arrived is read from here, and a
 * part that's further on is asked for by itself, so a book opens from its
 * contents and first chapter while the rest of it comes in. A server that
 * can't send parts, or doesn't let this origin ask for them, only makes the
 * reader wait for the download to get there.
 */
export class ArrivingFile implements ByteSource {
  private chunks: Uint8Array<ArrayBuffer>[] = []
  private received = 0
  private file?: Blob
  private failure?: unknown
  private waiting: {
    end: number
    resolve: () => void
    reject: (reason: unknown) => void
  }[] = []
  /** Parts that came by themselves. An EPUB's contents are often in the end of it, which is read first. */
  private ahead: { start: number; end: number; bytes: Blob }[] = []
  /** Whether the server has sent the parts asked of it so far. */
  private sendsParts = true
  /** The whole file, once it's here. */
  readonly whole: Promise<Blob>

  constructor(
    readonly size: number,
    type: string,
    body: ReadableStream<Uint8Array<ArrayBuffer>>,
    private readonly request: (start: number, end: number, signal: AbortSignal) => Promise<Blob>,
    arrived: (file: Blob) => void,
  ) {
    this.whole = this.download(body, type).then((file) => {
      arrived(file)
      return file
    })
    // Whoever needs the whole file hears that it failed. Nobody has to.
    this.whole.catch(() => {})
  }

  async read(start: number, end: number): Promise<Blob> {
    const had = this.ahead.find((part) => part.start <= start && end <= part.end)
    if (had) return had.bytes.slice(start - had.start, end - had.start)
    if (end - this.received <= nearby || !this.sendsParts) {
      try {
        await this.arrival(end)
      } catch {
        // The download broke off, so the part is asked for after all.
      }
    }
    if (end <= this.received) return this.piece(start, end)
    const overtaken = new AbortController()
    const part = this.request(start, end, overtaken.signal).then(
      (bytes) => {
        if (!this.file) this.ahead.push({ start, end, bytes })
        return bytes
      },
      (error: unknown) => {
        // A download that broke off says the connection failed, not that the
        // server can't send parts.
        if (this.failure === undefined && !overtaken.signal.aborted) this.sendsParts = false
        throw error
      },
    )
    try {
      return await Promise.any([part, this.arrival(end).then(() => this.piece(start, end))])
    } catch {
      throw unreachable()
    } finally {
      overtaken.abort()
    }
  }

  private async download(body: ReadableStream<Uint8Array<ArrayBuffer>>, type: string) {
    const reader = body.getReader()
    try {
      for (;;) {
        const { done, value } = await reader.read()
        if (done) break
        this.chunks.push(value)
        this.received += value.byteLength
        this.waiting = this.waiting.filter((wait) => {
          if (wait.end > this.received) return true
          wait.resolve()
          return false
        })
      }
    } catch (error) {
      this.fail(error)
      throw unreachable()
    }
    // A proxy on the way can pack a file without the browser saying so, and
    // then the length it gave was wrong. The file itself is still whole.
    if (this.received !== this.size) this.fail(new Error("The file has another length."))
    this.file = new Blob(this.chunks, { type })
    this.chunks = []
    this.ahead = []
    return this.file
  }

  private fail(reason: unknown) {
    this.failure = reason
    for (const wait of this.waiting.splice(0)) wait.reject(reason)
  }

  /** Resolves once the download has reached `end`. */
  private arrival(end: number): Promise<void> {
    if (end <= this.received) return Promise.resolve()
    if (this.failure !== undefined) return Promise.reject(this.failure)
    return new Promise((resolve, reject) => this.waiting.push({ end, resolve, reject }))
  }

  /** Bytes that have arrived. */
  private piece(start: number, end: number): Blob {
    if (this.file) return this.file.slice(start, end)
    const parts: Uint8Array<ArrayBuffer>[] = []
    let at = 0
    for (const chunk of this.chunks) {
      if (at >= end) break
      if (at + chunk.byteLength > start) {
        parts.push(chunk.subarray(Math.max(0, start - at), end - at))
      }
      at += chunk.byteLength
    }
    return new Blob(parts)
  }
}

/** Forgets one kept file, such as one that wouldn't open, so the next try downloads it again. */
export async function forgetFile(account: Account, path: string) {
  const cache = await openCache()
  await cache?.delete(`${account.server}${path}`).catch(() => false)
}

/** Forgets every kept file, such as when the last account signs out. */
export async function clearFiles() {
  if (typeof caches !== "undefined") await caches.delete(cacheName).catch(() => false)
}
