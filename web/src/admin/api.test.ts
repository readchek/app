import { afterEach, expect, test } from "bun:test"
import type { Session } from "../api.ts"
import { scanFailures } from "./api.ts"

const session = { server: "https://chek.test", token: "t" } as Session
const realFetch = globalThis.fetch

afterEach(() => {
  globalThis.fetch = realFetch
})

/** Answers the next requests with `respond`, and keeps the addresses asked for. */
function answerWith(respond: () => Response): string[] {
  const asked: string[] = []
  globalThis.fetch = (async (input: RequestInfo | URL) => {
    asked.push(String(input))
    return respond()
  }) as typeof fetch
  return asked
}

test("asks for a page of scan failures, from the cursor when there is one", async () => {
  const asked = answerWith(() =>
    Response.json({ items: [{ path: "a.cbz", reason: "cut short" }], nextCursor: "a.cbz" }),
  )
  const page = await scanFailures(session, 7, "Books/b c.epub")
  expect(page).toEqual({ items: [{ path: "a.cbz", reason: "cut short" }], nextCursor: "a.cbz" })
  expect(asked).toEqual([
    "https://chek.test/api/v1/libraries/7/scan/failures?limit=50&cursor=Books%2Fb+c.epub",
  ])
})

test("a server without the route has no scan failures to list", async () => {
  answerWith(() => Response.json({ code: "not_found", message: "no such route" }, { status: 404 }))
  expect(await scanFailures(session, 7)).toEqual({ items: [] })
})

test("an answer without items reads as an empty last page", async () => {
  answerWith(() => Response.json({}))
  expect(await scanFailures(session, 7)).toEqual({ items: [] })
})

test("other failures are still reported", async () => {
  answerWith(() => Response.json({ code: "forbidden", message: "admins only" }, { status: 403 }))
  expect(scanFailures(session, 7)).rejects.toThrow("Admins only.")
})
