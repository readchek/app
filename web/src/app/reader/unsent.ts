import { type Account, accountKey } from "../accounts.ts"
import { type Locator, type Progress, ProgressConflict, saveProgress } from "../client.ts"
import type { Positions } from "./keeper.ts"
import { isRefusedForGood, samePlace } from "./places.ts"

/**
 * A place read in this browser that the server may not have: the tab
 * closed, the network dropped or the session ended before its save was
 * answered. It waits here and is sent when the book or the app next opens.
 */
export type Unsent = {
  locator: Locator
  /** The server revision it was read on top of. */
  revision: number
  /**
   * Set while a save of it is on its way. One still set when the page comes
   * back was cut off mid-save, so the server may or may not have it.
   */
  sending?: true
  /** When it was reached, by this browser's clock. Only ever compared with that clock. */
  at?: number
}

type Send = typeof saveProgress

const prefix = "chek.unsent/"
const keyOf = (account: Account, id: number) => `${prefix}${accountKey(account)}/${id}`

function read(key: string): Unsent | undefined {
  try {
    const value = localStorage.getItem(key)
    const parsed = value ? (JSON.parse(value) as Partial<Unsent>) : undefined
    return parsed?.locator?.href && Number.isInteger(parsed.revision)
      ? (parsed as Unsent)
      : undefined
  } catch {
    return undefined
  }
}

function write(key: string, unsent: Unsent | undefined) {
  try {
    if (unsent) localStorage.setItem(key, JSON.stringify(unsent))
    else localStorage.removeItem(key)
  } catch {
    // Private browsing can refuse storage; the place then lasts only as long as the tab.
  }
}

/** The place waiting to be sent for a publication, if any. */
export function unsentPlace(account: Account, id: number): Unsent | undefined {
  return read(keyOf(account, id))
}

/** Where a publication opens, and what its first save builds on. */
export type Opening = {
  start: Locator | null
  revision: number
  /** A place left unsent last time, which the reader opens at and sends. */
  waiting?: Locator
}

/**
 * Decides where a publication opens, given the server's place for it. A
 * place left unsent here wins the start, and is then sent on top of the
 * revision it was read on, so the server refuses it if another device read
 * on meanwhile and the reader is asked which to keep.
 */
export function opening(account: Account, id: number, saved: Progress): Opening {
  const key = keyOf(account, id)
  const unsent = read(key)
  const fromServer = { start: saved.locator, revision: saved.revision }
  if (!unsent) return fromServer
  // The server has it, or it was cut off mid-save and the server has moved
  // on since. That save most likely arrived and was read past, so asking
  // would be asking about a place already given up.
  if (
    samePlace(unsent.locator, saved.locator) ||
    (unsent.sending && saved.revision !== unsent.revision)
  ) {
    write(key, undefined)
    return fromServer
  }
  return { start: unsent.locator, revision: unsent.revision, waiting: unsent.locator }
}

/** A publication's place, kept on the server and, until it's there, in this browser. */
export function serverPositions(
  account: Account,
  id: number,
  from: Opening,
  send: Send = saveProgress,
): Positions {
  const key = keyOf(account, id)
  let revision = from.revision
  return {
    waiting: from.waiting,
    note: (locator) => {
      // Opening a book isn't reading it: the place it opened at is the
      // server's already, until the reader has been somewhere else.
      if (!read(key) && samePlace(locator, from.start)) return
      write(key, { locator, revision, at: Date.now() })
    },
    save: async (locator, leaving) => {
      const noted = read(key)
      if (noted && samePlace(noted.locator, locator)) write(key, { ...noted, sending: true })
      try {
        revision = (await send(account, id, revision, locator, { keepalive: leaving })).revision
      } catch (error) {
        // Not on its way any more. It stays waiting unless the server can never take it.
        const left = read(key)
        if (left) write(key, isRefusedForGood(error) ? undefined : { ...left, sending: undefined })
        throw error
      }
      // A page turned meanwhile stays waiting, on top of this save.
      const left = read(key)
      if (left) {
        write(
          key,
          samePlace(left.locator, locator) ? undefined : { ...left, revision, sending: undefined },
        )
      }
    },
    prefer: (other) => {
      revision = other.revision
      const left = read(key)
      if (left) write(key, { ...left, revision, sending: undefined })
    },
    forget: () => write(key, undefined),
  }
}

/**
 * Sends every place waiting for `account`, so a book read on a bad
 * connection reaches other devices without being opened here again. One
 * another device read past stays for the reader to choose when the book
 * opens.
 */
// A wrong or changed clock can only delay a place by one visit: the reader
// sends it anyway when its book opens.
export async function sendUnsent(
  account: Account,
  options: { send?: Send; settledFor?: number } = {},
) {
  const send = options.send ?? saveProgress
  // A place reached moments ago belongs to a reader open in another tab,
  // which is about to send it itself.
  const settledFor = options.settledFor ?? 30_000
  const start = `${prefix}${accountKey(account)}/`
  const keys: string[] = []
  try {
    for (let index = 0; index < localStorage.length; index += 1) {
      const key = localStorage.key(index)
      if (key?.startsWith(start)) keys.push(key)
    }
  } catch {
    return
  }
  for (const key of keys) {
    const unsent = read(key)
    const id = Number(key.slice(start.length))
    if (!unsent || !Number.isInteger(id)) {
      write(key, undefined)
      continue
    }
    if (Math.abs(Date.now() - (unsent.at ?? 0)) < settledFor) continue
    try {
      await send(account, id, unsent.revision, unsent.locator)
      write(key, undefined)
    } catch (error) {
      if (error instanceof ProgressConflict) {
        if (samePlace(error.current.locator, unsent.locator) || unsent.sending)
          write(key, undefined)
      } else if (isRefusedForGood(error)) {
        write(key, undefined)
      }
    }
  }
}

/** Forgets the places waiting for an account that's being removed. */
export function forgetUnsent(account: Account) {
  const start = `${prefix}${accountKey(account)}/`
  try {
    const keys: string[] = []
    for (let index = 0; index < localStorage.length; index += 1) {
      const key = localStorage.key(index)
      if (key?.startsWith(start)) keys.push(key)
    }
    for (const key of keys) localStorage.removeItem(key)
  } catch {
    // Nothing was kept.
  }
}
