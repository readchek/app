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
   * Places sent on top of `revision` that got no answer at all. Any of them
   * may have arrived, so a server holding one of these holds this
   * browser's own earlier place, not another device's.
   */
  unanswered?: Locator[]
  /** When it was reached, by this browser's clock. Only ever compared with that clock. */
  at?: number
}

type Send = typeof saveProgress

const prefix = "chek.unsent/"
// By person as well as server: someone else signing in to the same server in
// this browser must never be handed, or send as theirs, the last person's place.
const ownerOf = (account: Account) => `${prefix}${accountKey(account)}/user-${account.user.id}/`
const keyOf = (account: Account, id: number) => `${ownerOf(account)}${id}`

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

/** Drops the place waiting to be sent for a publication, since its reader has just said otherwise. */
export function dropUnsent(account: Account, id: number) {
  write(keyOf(account, id), undefined)
}

/** Where a publication opens, and what its first save builds on. */
export type Opening = {
  start: Locator | null
  revision: number
  /** The place the server holds, which needs no saving again. */
  held: Locator | null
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
  const fromServer = { start: saved.locator, revision: saved.revision, held: saved.locator }
  if (!unsent) return fromServer
  // The server has it already: its save arrived and only the answer was lost.
  if (samePlace(unsent.locator, saved.locator)) {
    write(key, undefined)
    return fromServer
  }
  // The server has an earlier place of this browser's own, whose answer was
  // lost. The newer one goes over it without asking.
  const own = unsent.unanswered?.some((sent) => samePlace(sent, saved.locator))
  const revision = own ? saved.revision : unsent.revision
  return { start: unsent.locator, revision, held: saved.locator, waiting: unsent.locator }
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
  let unanswered: Locator[] = read(key)?.unanswered ?? []
  // What the server is known to hold. Saving it again would only raise the
  // revision, and put a device that never heard of this one in conflict.
  let held = from.held
  return {
    waiting: from.waiting,
    note: (locator) => {
      // Opening a book isn't reading it: the place it opened at is the
      // server's already, until the reader has been somewhere else.
      if (!read(key) && samePlace(locator, from.start)) return
      write(key, {
        locator,
        revision,
        at: Date.now(),
        unanswered: unanswered.length ? unanswered : undefined,
      })
    },
    save: async (locator, leaving) => {
      if (samePlace(held, locator)) {
        const left = read(key)
        if (left && samePlace(left.locator, locator)) write(key, undefined)
        return
      }
      // Twice at most: once more when the place in the way was this
      // browser's own.
      for (let attempt = 0; ; attempt += 1) {
        try {
          revision = (await send(account, id, revision, locator, { keepalive: leaving })).revision
          break
        } catch (error) {
          const left = read(key)
          if (error instanceof ProgressConflict) {
            const theirs = error.current.locator
            held = theirs
            if (samePlace(theirs, locator)) {
              // The server has this very place already.
              if (left && samePlace(left.locator, locator)) write(key, undefined)
            } else if (attempt === 0 && unanswered.some((sent) => samePlace(sent, theirs))) {
              // It has an earlier place sent from here whose answer was
              // lost. Servers that accept a repeated save never get here.
              revision = error.current.revision
              unanswered = []
              if (left) write(key, { ...left, revision, unanswered: undefined })
              continue
            }
          } else if (isRefusedForGood(error)) {
            if (left) write(key, undefined)
          } else {
            // No answer at all: it may have arrived all the same.
            unanswered = [...unanswered.filter((sent) => !samePlace(sent, locator)), locator].slice(
              -8,
            )
            if (left) write(key, { ...left, unanswered })
          }
          throw error
        }
      }
      unanswered = []
      held = locator
      // A page turned meanwhile stays waiting, on top of this save.
      const left = read(key)
      if (left) {
        write(
          key,
          samePlace(left.locator, locator)
            ? undefined
            : { ...left, revision, unanswered: undefined },
        )
      }
    },
    prefer: (other) => {
      revision = other.revision
      held = other.locator
      const left = read(key)
      if (left) write(key, { ...left, revision, unanswered: undefined })
    },
    forget: () => write(key, undefined),
  }
}

/**
 * Sends every place waiting for `account`, so a book read on a bad
 * connection reaches other devices without being opened here again. One
 * another device read past stays for the reader to choose when the book
 * opens. Answers whether a place was left for later because it was reached
 * only moments ago.
 */
// A wrong or changed clock can only delay a place by one visit: the reader
// sends it anyway when its book opens.
export async function sendUnsent(
  account: Account,
  options: { send?: Send; settledFor?: number } = {},
): Promise<boolean> {
  const send = options.send ?? saveProgress
  // A place reached moments ago belongs to a reader open in another tab,
  // which is about to send it itself.
  const settledFor = options.settledFor ?? 30_000
  const start = ownerOf(account)
  const keys: string[] = []
  let later = false
  try {
    for (let index = 0; index < localStorage.length; index += 1) {
      const key = localStorage.key(index)
      if (key?.startsWith(start)) keys.push(key)
    }
  } catch {
    return false
  }
  for (const key of keys) {
    const unsent = read(key)
    const id = Number(key.slice(start.length))
    if (!unsent || !Number.isInteger(id)) {
      write(key, undefined)
      continue
    }
    if (Math.abs(Date.now() - (unsent.at ?? 0)) < settledFor) {
      later = true
      continue
    }
    try {
      await send(account, id, unsent.revision, unsent.locator)
      write(key, undefined)
    } catch (error) {
      if (error instanceof ProgressConflict) {
        if (samePlace(error.current.locator, unsent.locator)) write(key, undefined)
      } else if (isRefusedForGood(error)) {
        write(key, undefined)
      }
    }
  }
  return later
}

/** Forgets the places waiting for an account that's being removed. */
export function forgetUnsent(account: Account) {
  const start = ownerOf(account)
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
