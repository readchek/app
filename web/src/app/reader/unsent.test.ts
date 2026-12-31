import { beforeEach, expect, test } from "bun:test"
import type { Account } from "../accounts.ts"
import type { Locator, Progress } from "../client.ts"

// The client listens on window for other tabs signing in, as it loads.
;(globalThis as { window?: unknown }).window ??= globalThis
const kept = new Map<string, string>()
;(globalThis as { localStorage?: unknown }).localStorage = {
  getItem: (key: string) => kept.get(key) ?? null,
  setItem: (key: string, value: string) => void kept.set(key, value),
  removeItem: (key: string) => void kept.delete(key),
  key: (index: number) => [...kept.keys()][index] ?? null,
  get length() {
    return kept.size
  },
}
const { ProgressConflict } = await import("../client.ts")
const { ApiError } = await import("../../api.ts")
const { opening, sendUnsent, serverPositions, unsentPlace, forgetUnsent } =
  await import("./unsent.ts")

const account = { server: "https://chek.test", token: "t", user: { id: 1 } } as Account
const at = (href: string) => ({ href, type: "image/jpeg", locations: {} }) as unknown as Locator
const progress = (revision: number, href?: string): Progress => ({
  revision,
  locator: href ? at(href) : null,
  device: null,
  updatedAt: null,
})

/** A server keeping one place, checking the revision like Chek's does. */
function server(start: Progress) {
  let current = start
  let down = false
  const send = async (_: Account, __: number, expected: number, locator: Locator) => {
    if (down) throw new ApiError("Couldn't reach your Chek server.", 0)
    if (expected !== current.revision) throw new ProgressConflict(current)
    current = { ...current, revision: current.revision + 1, locator }
    return current
  }
  return { send, current: () => current, setDown: (value: boolean) => void (down = value) }
}

beforeEach(() => kept.clear())

test("a place is kept in the browser until the server has it", async () => {
  const chek = server(progress(3, "page-1"))
  const positions = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  chek.setDown(true)
  positions.note?.(at("page-5"))
  expect(unsentPlace(account, 7)).toMatchObject({ locator: at("page-5"), revision: 3 })
  await expect(positions.save(at("page-5"))).rejects.toThrow()
  // The tab closes here. The place is still waiting.
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-5")

  chek.setDown(false)
  await positions.save(at("page-5"))
  expect(chek.current().locator?.href).toBe("page-5")
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("a page turned during a save stays waiting after it", async () => {
  const chek = server(progress(0))
  const positions = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  positions.note?.(at("page-1"))
  const saving = positions.save(at("page-1"))
  positions.note?.(at("page-2"))
  await saving
  // Built on the revision the save answered with, so sending it later doesn't conflict.
  expect(unsentPlace(account, 7)).toMatchObject({ locator: at("page-2"), revision: 1 })
})

test("a book opens at the place left unsent, and sends it", async () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  chek.setDown(true)
  first.note?.(at("page-5"))
  await first.save(at("page-5")).catch(() => {})
  chek.setDown(false)

  // The next visit: the server still has page 1.
  const opened = opening(account, 7, chek.current())
  expect(opened.start?.href).toBe("page-5")
  const positions = serverPositions(account, 7, opened, chek.send)
  expect(positions.waiting?.href).toBe("page-5")
  await positions.save(positions.waiting!)
  expect(chek.current()).toMatchObject({ revision: 4, locator: at("page-5") })
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("an unsent place another device read past is a conflict, never dropped or forced", async () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  chek.setDown(true)
  first.note?.(at("page-5"))
  chek.setDown(false)
  // A phone reads on meanwhile.
  await chek.send(account, 7, 3, at("page-40"))

  const opened = opening(account, 7, chek.current())
  // The reader opens where this browser was; the keeper's save then asks.
  expect(opened.start?.href).toBe("page-5")
  const positions = serverPositions(account, 7, opened, chek.send)
  const refused = await positions.save(positions.waiting!).catch((error: unknown) => error)
  expect(refused).toBeInstanceOf(ProgressConflict)
  expect(chek.current().locator?.href).toBe("page-40")
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-5")

  // Going to the phone's place forgets this one.
  positions.prefer(chek.current())
  positions.forget?.()
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("an unsent place the server already has isn't waiting", () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  first.note?.(at("page-5"))
  // The save was kept but its answer never came back.
  const opened = opening(account, 7, progress(4, "page-5"))
  expect(opened.waiting).toBeUndefined()
  expect(opened.revision).toBe(4)
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("unsent places go when the app opens, without opening each book", async () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  first.note?.(at("page-5"))
  await sendUnsent(account, { send: chek.send, settledFor: 0 })
  expect(chek.current()).toMatchObject({ revision: 4, locator: at("page-5") })
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("an unsent place in conflict waits for the reader to choose", async () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  first.note?.(at("page-5"))
  await chek.send(account, 7, 3, at("page-40"))
  await sendUnsent(account, { send: chek.send, settledFor: 0 })
  expect(chek.current().locator?.href).toBe("page-40")
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-5")
})

test("an unsent place in a book that's gone is dropped", async () => {
  const first = serverPositions(account, 7, opening(account, 7, progress(0)), async () => {
    throw new ApiError("Not found.", 404)
  })
  first.note?.(at("page-5"))
  await sendUnsent(account, {
    settledFor: 0,
    send: async () => {
      throw new ApiError("Not found.", 404)
    },
  })
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("removing an account forgets its unsent places, and only its own", () => {
  const other = { server: "https://other.test", token: "t", user: { id: 1 } } as Account
  serverPositions(account, 7, opening(account, 7, progress(0))).note?.(at("page-5"))
  serverPositions(other, 7, opening(other, 7, progress(0))).note?.(at("page-6"))
  forgetUnsent(account)
  expect(unsentPlace(account, 7)).toBeUndefined()
  expect(unsentPlace(other, 7)?.locator.href).toBe("page-6")
})

test("a place cut off mid-save is asked about when another device saved since", async () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), async () => {
    // The tab closes with the save on its way: no answer is ever seen, and it never arrived.
    return new Promise<Progress>(() => {})
  })
  first.note?.(at("page-5"))
  void first.save(at("page-5"), true)
  await chek.send(account, 7, 3, at("page-40"))

  // Never dropped: the book opens at this browser's place, and its save is refused.
  const opened = opening(account, 7, chek.current())
  expect(opened).toMatchObject({ start: at("page-5"), revision: 3, waiting: at("page-5") })
  await sendUnsent(account, { send: chek.send, settledFor: 0 })
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-5")
  expect(chek.current().locator?.href).toBe("page-40")
})

test("a place cut off mid-save that never arrived is sent when the book opens", async () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), async () => {
    return new Promise<Progress>(() => {})
  })
  first.note?.(at("page-5"))
  void first.save(at("page-5"), true)
  const opened = opening(account, 7, chek.current())
  expect(opened).toMatchObject({ start: at("page-5"), revision: 3, waiting: at("page-5") })
})

test("someone else signing in to the same server never gets the last person's place", async () => {
  const chek = server(progress(0))
  serverPositions(account, 7, opening(account, 7, progress(3, "page-1")), chek.send).note?.(
    at("page-8"),
  )
  const bob = { ...account, user: { id: 2 } } as Account
  expect(opening(bob, 7, chek.current())).toEqual({ start: null, revision: 0, held: null })
  await sendUnsent(bob, { send: chek.send, settledFor: 0 })
  expect(chek.current().revision).toBe(0)
  // It still waits for the person who read it.
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-8")
})

test("a save refused because the server already has that place stops waiting", async () => {
  const positions = serverPositions(account, 7, opening(account, 7, progress(3, "page-1")), () => {
    throw new ProgressConflict(progress(4, "page-5"))
  })
  positions.note?.(at("page-5"))
  await positions.save(at("page-5")).catch(() => {})
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("a place a reader in another tab only just reached is left to that tab", async () => {
  const chek = server(progress(3, "page-1"))
  serverPositions(account, 7, opening(account, 7, chek.current()), chek.send).note?.(at("page-5"))
  expect(await sendUnsent(account, { send: chek.send })).toBe(true)
  expect(chek.current().revision).toBe(3)
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-5")
})

test("opening a book without reading on leaves nothing waiting", () => {
  const chek = server(progress(3, "page-1"))
  const positions = serverPositions(account, 7, opening(account, 7, chek.current()), chek.send)
  positions.note?.(at("page-1"))
  expect(unsentPlace(account, 7)).toBeUndefined()
  // Having read on, going back to where it opened is a place like any other.
  positions.note?.(at("page-2"))
  positions.note?.(at("page-1"))
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-1")
})

/** A server whose next answers are lost on the way back, though the saves are kept. */
function lossy(chek: ReturnType<typeof server>, lose: number) {
  let left = lose
  return async (...args: Parameters<typeof chek.send>) => {
    const answer = await chek.send(...args).catch((error: unknown) => {
      if (left > 0) {
        left -= 1
        throw new ApiError("Couldn't reach your Chek server.", 0)
      }
      throw error
    })
    if (left > 0) {
      left -= 1
      throw new ApiError("Couldn't reach your Chek server.", 0)
    }
    return answer
  }
}

test("a newer place after a lost answer goes over this browser's own, without a conflict", async () => {
  const chek = server(progress(3, "page-1"))
  const positions = serverPositions(account, 7, opening(account, 7, chek.current()), lossy(chek, 1))
  positions.note?.(at("page-4"))
  await expect(positions.save(at("page-4"))).rejects.toThrow()
  expect(chek.current()).toMatchObject({ revision: 4, locator: at("page-4") })
  positions.note?.(at("page-5"))
  await positions.save(at("page-5"))
  expect(chek.current()).toMatchObject({ revision: 5, locator: at("page-5") })
  expect(unsentPlace(account, 7)).toBeUndefined()
})

test("two answers lost in a row still aren't taken for another device", async () => {
  const chek = server(progress(3, "page-1"))
  const positions = serverPositions(account, 7, opening(account, 7, chek.current()), lossy(chek, 2))
  positions.note?.(at("page-4"))
  await expect(positions.save(at("page-4"))).rejects.toThrow()
  positions.note?.(at("page-5"))
  await expect(positions.save(at("page-5"))).rejects.toThrow()
  positions.note?.(at("page-6"))
  await positions.save(at("page-6"))
  expect(chek.current()).toMatchObject({ revision: 5, locator: at("page-6") })
})

test("a lost answer is remembered across a closed tab", async () => {
  const chek = server(progress(3, "page-1"))
  const first = serverPositions(account, 7, opening(account, 7, chek.current()), lossy(chek, 1))
  first.note?.(at("page-4"))
  await expect(first.save(at("page-4"))).rejects.toThrow()
  first.note?.(at("page-5"))
  // The tab closes. The server has page 4, from this browser.
  const opened = opening(account, 7, chek.current())
  expect(opened).toMatchObject({ start: at("page-5"), revision: 4, waiting: at("page-5") })
  await serverPositions(account, 7, opened, chek.send).save(at("page-5"))
  expect(chek.current()).toMatchObject({ revision: 5, locator: at("page-5") })
})

test("another device's place after a lost answer is still a conflict", async () => {
  const chek = server(progress(3, "page-1"))
  const positions = serverPositions(account, 7, opening(account, 7, chek.current()), lossy(chek, 1))
  positions.note?.(at("page-4"))
  await expect(positions.save(at("page-4"))).rejects.toThrow()
  await chek.send(account, 7, 4, at("page-40"))
  positions.note?.(at("page-5"))
  expect(await positions.save(at("page-5")).catch((error: unknown) => error)).toBeInstanceOf(
    ProgressConflict,
  )
  expect(chek.current().locator?.href).toBe("page-40")
  expect(unsentPlace(account, 7)?.locator.href).toBe("page-5")
})

test("opening a book and saving where it already was sends nothing", async () => {
  const chek = server(progress(3, "page-4"))
  let sends = 0
  const positions = serverPositions(
    account,
    7,
    opening(account, 7, chek.current()),
    (who, id, expected, locator) => {
      sends += 1
      return chek.send(who, id, expected, locator)
    },
  )
  positions.note?.(at("page-4"))
  await positions.save(at("page-4"))
  expect(sends).toBe(0)
  expect(chek.current().revision).toBe(3)
  // Reading on saves, and coming back to that page then saves too.
  await positions.save(at("page-5"))
  await positions.save(at("page-4"))
  expect(sends).toBe(2)
  expect(chek.current()).toMatchObject({ revision: 5, locator: at("page-4") })
})
