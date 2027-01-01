// Opens the built app in a real browser, with the made-up server from
// server.ts answering for https://chek.test.

import { extname, join, resolve } from "node:path"
import { type Browser, type Page, chromium } from "playwright-core"
import type { Progress } from "../src/app/client.ts"
import { createServer, server, session } from "./server.ts"

// Another build can be checked too, such as one from before a change.
const dist = resolve(import.meta.dir, "..", process.env.DIST ?? "dist")
const app = "http://app.chek.test"
const types: Record<string, string> = {
  ".html": "text/html",
  ".js": "text/javascript",
  ".mjs": "text/javascript",
  ".css": "text/css",
  ".svg": "image/svg+xml",
  ".woff2": "font/woff2",
  ".png": "image/png",
}

// A new CI machine has taken over 15 seconds to start Chrome, so the second
// start is given far longer than the first.
const firstStart = 15_000
const secondStart = 60_000

/** How long both starts can take together, for the hook that launches the browser. */
export const launchLimit = firstStart + secondStart + 5_000

/** A browser that's already on the machine: CI's Chrome, or the one CHROME_PATH names. */
export async function launch(): Promise<Browser> {
  const executablePath = process.env.CHROME_PATH
  const which = executablePath ? { executablePath } : { channel: "chrome" }
  try {
    return await chromium.launch({ ...which, timeout: firstStart })
  } catch (error) {
    // Chrome sometimes hangs as it starts on a new CI machine. Starting it
    // again hides nothing about the app, since no check has run yet.
    console.log(
      `::warning::The browser didn't start, so it's started again: ${String(error).split("\n")[0]}`,
    )
    return chromium.launch({ ...which, timeout: secondStart })
  }
}

export type Options = {
  signedIn?: boolean
  dark?: boolean
  phone?: boolean
  touch?: boolean
  width?: number
  reading?: Record<string, Progress>
}

/** Opens `path` in a page of its own, as someone signed in unless told otherwise. */
export async function open(browser: Browser, path: string, options: Options = {}): Promise<Page> {
  const context = await browser.newContext({
    colorScheme: options.dark ? "dark" : "light",
    viewport: options.width
      ? { width: options.width, height: 640 }
      : options.phone
        ? { width: 390, height: 844 }
        : { width: 1280, height: 800 },
    hasTouch: options.touch ?? false,
    isMobile: options.touch ?? false,
    reducedMotion: "reduce",
    serviceWorkers: "block",
  })
  if (options.signedIn !== false) {
    await context.addInitScript(
      ([value]) => {
        localStorage.setItem("chek.accounts", `[${value}]`)
        sessionStorage.setItem("chek.session", value!)
      },
      [JSON.stringify(session)],
    )
  }
  const answer = createServer(options.reading)
  await context.route("**/*", async (route) => {
    const request = route.request()
    const url = new URL(request.url())
    if (url.origin === server) {
      const cors = {
        "access-control-allow-origin": "*",
        "access-control-allow-headers": "*",
        "access-control-allow-methods": "*",
      }
      if (request.method() === "OPTIONS") return route.fulfill({ status: 204, headers: cors })
      const response = await answer(
        new Request(request.url(), {
          method: request.method(),
          body: request.postDataBuffer() as BodyInit | null,
        }),
      )
      return route.fulfill({
        status: response.status,
        headers: { ...Object.fromEntries(response.headers), ...cors },
        body: Buffer.from(await response.arrayBuffer()),
      })
    }
    if (url.origin !== app) return route.abort()
    const name = join(dist, decodeURIComponent(url.pathname))
    const file = Bun.file(
      extname(name) && (await Bun.file(name).exists()) ? name : join(dist, "index.html"),
    )
    return route.fulfill({
      contentType: types[extname(file.name!)] ?? "application/octet-stream",
      body: Buffer.from(await file.arrayBuffer()),
    })
  })
  const page = await context.newPage()
  await page.goto(app + path)
  return page
}
