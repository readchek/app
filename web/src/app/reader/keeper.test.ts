import { expect, test } from "bun:test"
import { createRoot } from "solid-js"
import type { Locator } from "../client.ts"

// The client listens on window for other tabs signing in, as it loads.
;(globalThis as { window?: unknown }).window ??= globalThis
const { ProgressConflict } = await import("../client.ts")
const { createKeeper } = await import("./keeper.ts")

const at = (href: string) => ({ href, type: "image/jpeg", locations: {} }) as unknown as Locator
const wait = (ms: number) => new Promise((resolve) => setTimeout(resolve, ms))

/** A server that answers each save when told to, and checks the revision like Chek's does. */
function server() {
  let revision = 1
  const sent: { href: string; expected: number }[] = []
  const answers: (() => void)[] = []
  let expected = revision
  const positions = {
    save: (locator: Locator) => {
      const expecting = expected
      sent.push({ href: locator.href, expected: expecting })
      return new Promise<void>((resolve, reject) => {
        answers.push(() => {
          if (expecting !== revision) {
            reject(new ProgressConflict({ revision } as never))
            return
          }
          revision += 1
          expected = revision
          resolve()
        })
      })
    },
    prefer: () => {},
  }
  const answer = async () => {
    answers.shift()?.()
    await wait(0)
  }
  return { positions, sent, answer }
}

test("a place kept while a save is in flight goes after it, with the new revision", async () => {
  const { positions, sent, answer } = server()
  await createRoot(async (dispose) => {
    const keeper = createKeeper(positions, 5)
    keeper.keep(at("page-1"))
    await wait(10)
    keeper.keep(at("page-2"))
    await wait(10)
    keeper.keep(at("page-3"))
    await wait(10)
    // Only the first save is out.
    expect(sent).toEqual([{ href: "page-1", expected: 1 }])
    await answer()
    // Then only the newest place, expecting the revision the first answered.
    expect(sent).toEqual([
      { href: "page-1", expected: 1 },
      { href: "page-3", expected: 2 },
    ])
    await answer()
    expect(keeper.conflict()).toBeUndefined()
    dispose()
  })
})

test("leaving while a save is in flight still saves the last place", async () => {
  const { positions, sent, answer } = server()
  let keeper!: ReturnType<typeof createKeeper>
  const dispose = createRoot((dispose) => {
    keeper = createKeeper(positions, 5)
    return dispose
  })
  keeper.keep(at("page-1"))
  await wait(10)
  keeper.keep(at("page-2"))
  dispose()
  expect(sent.map((s) => s.href)).toEqual(["page-1"])
  await answer()
  expect(sent).toEqual([
    { href: "page-1", expected: 1 },
    { href: "page-2", expected: 2 },
  ])
  await answer()
  expect(keeper.conflict()).toBeUndefined()
})

/** Positions whose saves fail or conflict as each test says. */
function flaky(answers: (() => void | Promise<never>)[]) {
  const sent: string[] = []
  const preferred: (number | undefined)[] = []
  let forgotten = 0
  const positions = {
    save: async (locator: Locator) => {
      sent.push(locator.href)
      await answers.shift()?.()
    },
    prefer: (other: { revision?: number }) => void preferred.push(other.revision),
    forget: () => void (forgotten += 1),
  }
  return { positions, sent, preferred, forgotten: () => forgotten }
}

const offline = () => Promise.reject(new Error("offline"))

test("a save that couldn't reach the server is sent again without a page turn", async () => {
  const { positions, sent } = flaky([offline, offline])
  await createRoot(async (dispose) => {
    const keeper = createKeeper(positions, 5, 10)
    keeper.keep(at("page-1"))
    await wait(15)
    expect(sent).toEqual(["page-1"])
    // The reader stays on the page. The place goes again, a little later each time.
    await wait(15)
    expect(sent).toEqual(["page-1", "page-1"])
    await wait(40)
    expect(sent).toEqual(["page-1", "page-1", "page-1"])
    // It was kept, so nothing more is sent.
    await wait(100)
    expect(sent.length).toBe(3)
    expect(keeper.conflict()).toBeUndefined()
    dispose()
  })
})

test("a place waiting for the network goes as soon as it's back", async () => {
  const { positions, sent } = flaky([offline])
  await createRoot(async (dispose) => {
    const keeper = createKeeper(positions, 5, 10_000)
    keeper.keep(at("page-1"))
    await wait(15)
    expect(sent).toEqual(["page-1"])
    dispatchEvent(new Event("online"))
    await wait(5)
    expect(sent).toEqual(["page-1", "page-1"])
    expect(keeper.conflict()).toBeUndefined()
    dispose()
  })
})

test("a save the server refuses for good isn't sent over and over", async () => {
  const { ApiError } = await import("../../api.ts")
  const gone = () => Promise.reject(new ApiError("The book was removed.", 404))
  const { positions, sent } = flaky([gone])
  await createRoot(async (dispose) => {
    const keeper = createKeeper(positions, 5, 10)
    keeper.keep(at("page-1"))
    await wait(60)
    expect(sent).toEqual(["page-1"])
    dispose()
  })
})

test("a conflict with this device's own place doesn't ask", async () => {
  // The first save was kept but its answer was lost, so the server is a
  // revision ahead with the very place this device sent.
  const own = () =>
    Promise.reject(new ProgressConflict({ revision: 2, locator: at("page-1") } as never))
  const { positions, sent, preferred } = flaky([own])
  await createRoot(async (dispose) => {
    const keeper = createKeeper(positions, 5, 10)
    keeper.keep(at("page-1"))
    await wait(40)
    expect(keeper.conflict()).toBeUndefined()
    expect(preferred).toEqual([2])
    expect(sent).toEqual(["page-1"])
    dispose()
  })
})

test("a server that lost its copy takes this device's place without asking", async () => {
  const empty = () => Promise.reject(new ProgressConflict({ revision: 0, locator: null } as never))
  const { positions, sent, preferred } = flaky([empty])
  await createRoot(async (dispose) => {
    const keeper = createKeeper(positions, 5, 10)
    keeper.keep(at("page-7"))
    await wait(40)
    expect(keeper.conflict()).toBeUndefined()
    expect(preferred).toEqual([0])
    expect(sent).toEqual(["page-7", "page-7"])
    dispose()
  })
})

test("a place left unsent last time is sent when the book opens", async () => {
  const { positions, sent } = flaky([])
  await createRoot(async (dispose) => {
    const keeper = createKeeper({ ...positions, waiting: at("page-9") }, 5, 10)
    await wait(20)
    expect(sent).toEqual(["page-9"])
    expect(keeper.conflict()).toBeUndefined()
    dispose()
  })
})

test("taking the other device's place forgets the one waiting here", async () => {
  const other = () =>
    Promise.reject(new ProgressConflict({ revision: 5, locator: at("page-40") } as never))
  const { positions, sent, forgotten } = flaky([other])
  await createRoot(async (dispose) => {
    const keeper = createKeeper({ ...positions, waiting: at("page-9") }, 5, 10)
    await wait(20)
    expect(keeper.conflict()?.revision).toBe(5)
    expect(keeper.takeTheirs()?.locator?.href).toBe("page-40")
    expect(forgotten()).toBe(1)
    await wait(40)
    expect(sent).toEqual(["page-9"])
    dispose()
  })
})

test("a reader that has closed stops trying; the place waits for the app", async () => {
  const { positions, sent } = flaky([offline, offline, offline, offline])
  let keeper!: ReturnType<typeof createKeeper>
  const dispose = createRoot((dispose) => {
    keeper = createKeeper(positions, 5, 5)
    return dispose
  })
  keeper.keep(at("page-1"))
  dispose()
  await wait(60)
  expect(sent).toEqual(["page-1"])
})
