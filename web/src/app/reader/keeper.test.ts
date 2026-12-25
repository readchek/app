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
