// Covers and pages need the account's token, which an <img src> can't send,
// so they're fetched here and shown from object URLs. Fetched images are
// kept in the Cache API, keyed by their address without the token, so a
// return visit shows them at once. Every image leaves here typed by its
// own bytes, never by the server's Content-Type, so an object URL made
// from one can't open as a page; see imageType.ts.

import type { Account } from "./accounts.ts"
import { pictureSize } from "@readchek/reader"
import { typedImage } from "./imageType.ts"

const cacheName = "chek-images-1"
// Covers change only when a file does. A week keeps them fresh enough
// without asking the server again on every visit.
const freshFor = 7 * 24 * 60 * 60 * 1000
const storedAt = "x-chek-stored-at"

const inFlight = new Map<string, Promise<Blob>>()

let opened: Promise<Cache | undefined> | undefined

function openCache(): Promise<Cache | undefined> {
  // The Cache API exists only on https and localhost, which leaves out a
  // server's own page on a plain http home network. Those fetch each time.
  if (typeof caches === "undefined") return Promise.resolve(undefined)
  // Opened once: Safari takes a while over each open, and a shelf asks for
  // twenty covers at once.
  opened ??= caches.open(cacheName).catch(() => undefined)
  return opened
}

async function fetchImage(account: Account, url: string): Promise<Blob> {
  const cache = await openCache()
  const cached = await cache?.match(url)
  if (cached && Date.now() - Number(cached.headers.get(storedAt)) < freshFor) {
    // Typed again on the way out: an entry kept by an older version has
    // the type its server sent.
    return typedImage(await cached.blob())
  }
  let response: Response
  try {
    response = await fetch(url, { headers: { Authorization: `Bearer ${account.token}` } })
  } catch (error) {
    if (cached) return cached.blob()
    throw error
  }
  if (!response.ok) {
    // An image the server can't give now is better shown stale than not at all.
    if (cached) return typedImage(await cached.blob())
    throw new Error(`The server answered ${response.status} for an image.`)
  }
  const blob = await typedImage(await response.blob())
  if (cache) {
    const headers = new Headers({ "Content-Type": blob.type, [storedAt]: String(Date.now()) })
    void cache.put(url, new Response(blob, { headers })).catch(() => {})
  }
  return blob
}

/**
 * The address of an image path on the account's server, or nothing when the
 * path would lead anywhere else. Paths come from extensions' data, so one
 * such as `@elsewhere.example/x` must not carry the token off the server.
 */
function imageURL(account: Account, path: string): string | undefined {
  if (!path.startsWith("/") || path.startsWith("//")) return undefined
  const url = `${account.server}${path}`
  try {
    return new URL(url).origin === new URL(account.server).origin ? url : undefined
  } catch {
    return undefined
  }
}

/** An image from the account's server, by its API path. Concurrent asks for one image share a fetch. */
export function loadImage(account: Account, path: string): Promise<Blob> {
  const url = imageURL(account, path)
  if (!url) return Promise.reject(new Error("That image isn't on the server."))
  const key = `${account.token}\n${url}`
  let pending = inFlight.get(key)
  if (!pending) {
    pending = fetchImage(account, url).finally(() => inFlight.delete(key))
    inFlight.set(key, pending)
  }
  return pending
}

// Far enough into a picture's file for its size, past a color profile or a thumbnail.
const sizeWithin = 256 * 1024

/**
 * An image's size in pixels, from the start of its file: the rest isn't
 * downloaded. Undefined when the start doesn't say.
 */
export async function loadImageSize(
  account: Account,
  path: string,
  signal: AbortSignal,
): Promise<{ width: number; height: number } | undefined> {
  const url = imageURL(account, path)
  if (!url) return undefined
  const cached = await (await openCache())?.match(url)
  if (cached) {
    const head = (await cached.blob()).slice(0, sizeWithin)
    return pictureSize(new Uint8Array(await head.arrayBuffer()))
  }
  const enough = new AbortController()
  const stop = () => enough.abort()
  signal.addEventListener("abort", stop, { once: true })
  try {
    const response = await fetch(url, {
      headers: { Authorization: `Bearer ${account.token}` },
      signal: enough.signal,
    })
    const reader = response.ok ? response.body?.getReader() : undefined
    if (!reader) return undefined
    let bytes = new Uint8Array()
    while (bytes.length < sizeWithin) {
      const { done, value } = await reader.read()
      if (done) break
      const longer = new Uint8Array(bytes.length + value.length)
      longer.set(bytes)
      longer.set(value, bytes.length)
      bytes = longer
      const size = pictureSize(bytes)
      if (size) return size
    }
    return undefined
  } finally {
    signal.removeEventListener("abort", stop)
    stop()
  }
}

/** An image that changes each time it's asked for, such as a frame of the server's browser. It isn't kept. */
export async function loadLiveImage(account: Account, path: string): Promise<Blob> {
  const url = imageURL(account, path)
  if (!url) throw new Error("That image isn't on the server.")
  const response = await fetch(url, {
    cache: "no-store",
    headers: { Authorization: `Bearer ${account.token}` },
  })
  if (!response.ok) throw new Error(`The server answered ${response.status} for an image.`)
  return typedImage(await response.blob())
}

/** Forgets every kept image, such as when the last account signs out. */
export async function clearImages() {
  opened = undefined
  if (typeof caches !== "undefined") await caches.delete(cacheName).catch(() => false)
}
