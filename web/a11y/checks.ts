// What a browser can check of how Chek works without a mouse or without
// seeing it: axe's rules on every screen, and how focus moves. Run after a
// build with `bun run test:a11y`. What needs a person and a screen reader is
// on the checklist instead.

import { afterAll, beforeAll, test as bunTest, expect } from "bun:test"
import type { Browser, Page, Route } from "playwright-core"
import { type Options, launch, launchLimit, open } from "./browser.ts"
import { reading } from "./server.ts"

// CI splits the checks over several machines: SHARD=2/3 runs every third one,
// from the second. Together the shards run each check exactly once.
const [shard, shards] = (process.env.SHARD ?? "1/1").split("/").map(Number) as [number, number]
if (!(Number.isInteger(shard) && Number.isInteger(shards) && shard >= 1 && shard <= shards))
  throw new Error(`SHARD must be like 2/3, not ${process.env.SHARD}`)
let listed = 0
const test = {
  concurrent(name: string, check: () => Promise<void>) {
    if (listed++ % shards === shard - 1) bunTest.concurrent(name, check)
  },
}

const site = "/sites/chek.test/page.chek.peppercarrot"
const chapter =
  "/chapter/chek.test/page.chek.peppercarrot?series=ferry&chapter=two&title=Crossing%202"

const screens: Record<string, string> = {
  "/": "home",
  "/following": "following",
  "/shared": "shared libraries",
  "/shared/chek.test/libraries/1": "library",
  "/shared/chek.test/series/1": "series",
  "/shared/chek.test/books/1": "book",
  "/sites": "sites",
  "/sites/chek.test/manage": "manage sites",
  [site]: "site",
  [`${site}/series?id=ferry`]: "site series",
  "/search": "search",
  "/search?q=night": "search results",
  "/settings": "settings",
  "/settings/chek.test": "account settings",
  "/settings/content": "content settings",
  "/sign-in": "sign in",
  // A link from the app stops to ask before it signs in.
  "/sign-in?server=chek.test#code=one": "sign in from a link",
  "/settings/content?server=chek.test#code=one": "content settings from a link",
  "/read/chek.test/1": "comic reader",
  "/read/chek.test/3": "book reader",
  [chapter]: "chapter reader",
  "/admin/libraries": "admin libraries",
  "/admin/libraries/new": "admin new library",
  "/admin/libraries/2": "admin library",
  "/admin/libraries/3": "admin Komga library",
  "/admin/users": "admin people",
  "/admin/users/new": "admin new person",
  "/admin/users/2": "admin person",
  "/admin/extensions": "admin extensions",
  "/admin/settings": "admin settings",
  "/nope": "missing",
}
const readers = ["/read/chek.test/1", "/read/chek.test/3", chapter]

let browser: Browser
let axe: string
beforeAll(async () => {
  browser = await launch()
  axe = await Bun.file(Bun.resolveSync("axe-core/axe.min.js", import.meta.dir)).text()
}, launchLimit)
afterAll(() => browser?.close())

/** Runs `check` on `path` once the screen has settled. */
async function on(path: string, options: Options, check: (page: Page) => Promise<void>) {
  const page = await open(browser, path, { reading, ...options })
  try {
    await page.waitForLoadState("networkidle")
    await page.locator("h1").first().waitFor({ state: "attached" })
    await check(page)
  } finally {
    await page.context().close()
  }
}

/** What axe finds wrong, one line for each element. */
async function violations(page: Page): Promise<string[]> {
  await page.evaluate(axe)
  return page.evaluate(async () => {
    const { axe } = window as unknown as { axe: typeof import("axe-core") }
    const result = await axe.run(document, {
      iframes: false,
      runOnly: ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa", "wcag22aa", "best-practice"],
    })
    return result.violations.flatMap((rule) =>
      rule.nodes.map((node) => `${rule.id}: ${node.target.join(" ")} (${rule.help})`),
    )
  })
}

const focused = (page: Page) =>
  page.evaluate(() => {
    const element = document.activeElement as HTMLElement | null
    return element === document.body || !element
      ? "nothing"
      : element.id === "main"
        ? "main"
        : (element.getAttribute("aria-label") ?? element.textContent ?? "").trim()
  })

/** How much of the reader's top bar shows, from 0 to 1. */
const barOpacity = (page: Page) =>
  page.locator("header:has(h1)").evaluate((node) => Number(getComputedStyle(node).opacity))

const looks: Record<string, Options> = {
  light: {},
  dark: { dark: true },
  phone: { phone: true, touch: true },
}
for (const [path, name] of Object.entries(screens)) {
  for (const [look, options] of Object.entries(looks)) {
    test.concurrent(`axe: ${name}, ${look}`, () =>
      on(path, options, async (page) => expect(await violations(page)).toEqual([])))
  }
}
for (const path of ["/", "/admin"]) {
  test.concurrent(`axe: ${path} signed out`, () =>
    on(path, { signedIn: false }, async (page) => expect(await violations(page)).toEqual([])))
}

/** Opens what only shows on request, by pressing the named controls. */
const overlays: [name: string, path: string, press: (page: Page) => Promise<void>][] = [
  ["search palette", "/", (page) => page.keyboard.press("/")],
  [
    "contents",
    readers[1]!,
    (page) => page.getByRole("button", { name: "Contents" }).press("Enter"),
  ],
  ["chapters", chapter, (page) => page.getByRole("button", { name: "Chapters" }).press("Enter")],
  ...readers.map((path): (typeof overlays)[number] => [
    `reading settings, ${screens[path]}`,
    path,
    (page) => page.getByRole("button", { name: "Reading settings" }).press("Enter"),
  ]),
  [
    "comments",
    chapter,
    (page) =>
      page
        .getByRole("button", { name: /comment/i })
        .first()
        .press("Enter"),
  ],
  [
    "folder picker",
    "/admin/libraries/new",
    (page) => page.getByRole("button", { name: "Browse" }).press("Enter"),
  ],
  [
    "files a scan left out",
    "/admin/libraries",
    (page) => page.getByRole("button", { name: /couldn't be read/ }).press("Enter"),
  ],
  [
    "what to mark a series as",
    "/shared/chek.test/series/1",
    (page) =>
      page.getByRole("button", { name: "More for Night Ferry", exact: true }).press("Enter"),
  ],
  [
    "remove repository",
    "/admin/extensions",
    (page) => page.getByRole("button", { name: /^Remove/ }).press("Enter"),
  ],
]
for (const [name, path, press] of overlays) {
  for (const dark of [false, true]) {
    test.concurrent(`open and close by keyboard: ${name}${dark ? ", dark" : ""}`, () =>
      on(path, { dark }, async (page) => {
        await press(page)
        const panel = page.locator("[role=dialog], [role=alertdialog], [role=menu]").last()
        await panel.waitFor()
        await page.waitForTimeout(300)
        // A menu sits outside the landmarks, as a dialog does, which axe only
        // allows a dialog. Its button, which opens it, is in one.
        const menu = (await panel.getAttribute("role")) === "menu"
        const found = await violations(page)
        expect(found.filter((one) => !(menu && one.startsWith("region: body >")))).toEqual([])
        expect(await panel.evaluate((node) => node.contains(document.activeElement))).toBe(true)
        await page.keyboard.press("Escape")
        await panel.waitFor({ state: "detached" })
        await page.waitForTimeout(100)
        // Back on the control that opened it. The palette's key has none.
        if (path !== "/") expect(await focused(page)).not.toMatch(/^(nothing|main)$/)
      }))
  }
}

test.concurrent("every screen has a title of its own", async () => {
  const titles: string[] = []
  for (const path of Object.keys(screens)) {
    // A reader is named after what it reads, as that book's own screen is.
    // A link's question is asked on the screen the link opens.
    if (path === "/search?q=night" || path.includes("#code=") || readers.includes(path)) continue
    await on(path, {}, async (page) => void titles.push(await page.title()))
  }
  expect(titles.filter((title, index) => titles.indexOf(title) !== index)).toEqual([])
})

for (const path of ["/", "/admin/libraries"]) {
  test.concurrent(`the first Tab stop skips to the content: ${path}`, () =>
    on(path, {}, async (page) => {
      await page.keyboard.press("Tab")
      expect(await focused(page)).toBe("Skip to content")
      await page.keyboard.press("Enter")
      expect(await focused(page)).toBe("main")
    }))
}

test.concurrent("a new screen takes focus and is announced, and Back returns to the link", () =>
  on("/shared/chek.test/libraries/1", {}, async (page) => {
    const link = page.locator("main a", { hasText: "Night Ferry" }).first()
    await link.focus()
    await page.keyboard.press("Enter")
    await page.waitForURL(/series\/1/)
    await page.waitForFunction(() => document.activeElement?.id === "main")
    await page.waitForFunction(() =>
      [...document.querySelectorAll("[role=status]")].some((node) =>
        node.textContent?.includes("Night Ferry"),
      ),
    )
    await page.goBack()
    await page.waitForFunction(() => document.activeElement?.textContent?.includes("Night Ferry"))
  }))

// A long grid draws only the rows near the screen, so the rest must turn up
// as the keyboard or a screen reader gets to them.
test.concurrent("a long grid can be read, tabbed through and come back to", () =>
  on("/shared/chek.test/libraries/1", {}, async (page) => {
    await page.route(/\/libraries\/1\/series\?/, (route) => {
      const start = Number(new URL(route.request().url()).searchParams.get("cursor") ?? 0)
      const items = Array.from({ length: Math.min(100, 400 - start) }, (_, index) => ({
        id: start + index + 1,
        libraryId: 1,
        title: `Long Run ${start + index + 1}.`,
        publicationCount: 1,
        coverPublicationId: null,
      }))
      const next = start + items.length
      return route.fulfill({ json: { items, nextCursor: next < 400 ? String(next) : null } })
    })
    await page.reload({ waitUntil: "networkidle" })
    const card = (number: number) => page.locator("main li a", { hasText: `Long Run ${number}.` })
    for (let tries = 0; tries < 40 && !(await card(400).count()); tries++) {
      await page.evaluate(() => scrollTo(0, document.body.scrollHeight))
      await page.waitForTimeout(150)
    }
    await card(400).waitFor()
    expect(await card(1).count()).toBe(0)
    expect(await violations(page)).toEqual([])
    // Shift+Tab goes back through every card, past the rows drawn at first.
    await card(400).focus()
    for (let number = 399; number >= 300; number--) {
      await page.keyboard.press("Shift+Tab")
      await page.waitForTimeout(30)
      expect(await focused(page)).toContain(`Long Run ${number}.`)
    }
    await page.keyboard.press("Enter")
    await page.waitForURL(/series\/300/)
    await page.waitForFunction(() => document.activeElement?.id === "main")
    await page.goBack()
    await page.waitForFunction(() => document.activeElement?.textContent?.includes("Long Run 300."))
  }))

test.concurrent("a long library is sorted and jumped through from the keyboard", () =>
  on("/shared/chek.test/libraries/1", {}, async (page) => {
    const asked: string[] = []
    await page.route(/\/libraries\/1\/series\/letters/, (route) =>
      route.fulfill({ json: { items: ["#", "A", "M"] } }),
    )
    await page.route(/\/libraries\/1\/series\?/, (route) => {
      const query = new URL(route.request().url()).searchParams
      asked.push(`${query.get("sort") ?? ""}:${query.get("from") ?? ""}`)
      const items = Array.from({ length: 60 }, (_, index) => ({
        id: index + 1,
        libraryId: 1,
        title: `Long Run ${index + 1}.`,
        publicationCount: 1,
        coverPublicationId: null,
      }))
      return route.fulfill({ json: { items } })
    })
    await page.reload({ waitUntil: "networkidle" })

    await page.getByRole("button", { name: "Jump to a letter" }).focus()
    await page.keyboard.press("Enter")
    await page.getByRole("dialog", { name: "Jump to a letter" }).waitFor()
    expect(await violations(page)).toEqual([])
    await page.getByRole("button", { name: "M", exact: true }).focus()
    await page.keyboard.press("Enter")
    await page.waitForURL(/from=M/)
    await page.waitForFunction(() => document.activeElement?.textContent?.startsWith("From M"))

    await page.getByRole("button", { name: "Sort by Title" }).focus()
    await page.keyboard.press("Enter")
    await page.getByRole("menuitemradio", { name: "Title", checked: true }).waitFor()
    // Once it has faded in. A menu is drawn outside the landmarks on purpose.
    await page.waitForTimeout(600)
    expect((await violations(page)).filter((found) => !found.startsWith("region:"))).toEqual([])
    await page.getByRole("menuitemradio", { name: "Recently read" }).focus()
    await page.keyboard.press("Enter")
    await page.waitForURL(/sort=read$/)
    await page.waitForFunction(() => document.activeElement?.textContent?.includes("Recently read"))
    expect(asked.slice(-3)).toEqual([":", ":M", "read:"])
  }))

test.concurrent("a server that can't sort shows no choice of it", () =>
  on("/shared/chek.test/libraries/1", {}, async (page) => {
    await page.route(/\/series\/letters/, (route) => route.fulfill({ status: 404, json: {} }))
    await page.reload({ waitUntil: "networkidle" })
    await page.getByRole("link", { name: /Night Ferry/ }).waitFor()
    expect(await page.getByRole("button", { name: /Sort by|letter/ }).count()).toBe(0)
  }))

for (const path of readers) {
  test.concurrent(`reader controls answer the keyboard: ${screens[path]}`, () =>
    on(path, {}, async (page) => {
      // Left alone, the controls hide.
      await page.mouse.move(640, 400)
      await page.waitForTimeout(3500)
      const close = page
        .getByRole("link", { name: "Close" })
        .or(page.getByRole("button", { name: "Close" }))
      const opacity = () =>
        close.first().evaluate((node) => {
          let value = 1
          for (let at: Element | null = node; at; at = at.parentElement)
            value *= Number(getComputedStyle(at).opacity)
          return value
        })
      expect(await opacity()).toBe(0)
      // Tab reaches them, and they stay for as long as focus does.
      const slider = page.getByRole("slider")
      for (let presses = 0; presses < 20; presses++) {
        await page.keyboard.press("Tab")
        if (await slider.evaluate((node) => node === document.activeElement)) break
      }
      expect(await slider.evaluate((node) => node === document.activeElement)).toBe(true)
      await page.waitForTimeout(3500)
      expect(await opacity()).toBe(1)
      expect(await slider.getAttribute("aria-valuetext")).toMatch(
        path === readers[1] ? /%/ : /^Page \d+ of 4$/,
      )
    }))
}

for (const path of readers) {
  test.concurrent(`the slider's keys turn the page: ${screens[path]}`, () =>
    on(path, path === readers[1] ? { reading: {}, width: 600 } : { reading: {} }, async (page) => {
      const said = page.getByRole("status").filter({ hasText: /Page/ }).first()
      const slider = page.getByRole("slider")
      await slider.focus()
      const press = async (key: string) => {
        await slider.press(key)
        await page.waitForTimeout(400)
        return said.textContent()
      }
      // Every press forward goes somewhere new until the last page, and
      // stops there rather than opening the next chapter.
      const places: (string | null)[] = [await said.textContent()]
      for (let at = await press("ArrowRight"); at !== places.at(-1); at = await press("ArrowRight"))
        places.push(at)
      expect(new Set(places).size).toBe(places.length)
      expect(places.length).toBeGreaterThan(2)
      expect(await press("Home")).toBe(places[0]!)
      expect(await press("End")).toBe(places.at(-1)!)
      const back = await press("ArrowLeft")
      expect(back).toBe(places.at(-2)!)
      expect(await slider.evaluate((node) => node === document.activeElement)).toBe(true)
      // Leaving the slider leaves the page where it is.
      await page.keyboard.press("Tab")
      await page.waitForTimeout(400)
      expect(await said.textContent()).toBe(back)
    }))
}

test.concurrent("the slider doesn't go back into the chapter before", () =>
  on(chapter, { reading: {} }, async (page) => {
    // Onto the page before the first, which names the chapter before.
    await page.keyboard.press("ArrowLeft")
    await page.waitForTimeout(400)
    const slider = page.getByRole("slider")
    await slider.focus()
    await slider.press("ArrowLeft")
    await page.waitForTimeout(800)
    expect(page.url()).toContain("chapter=two")
  }))

test.concurrent("controls go once a chosen chapter is being read", () =>
  on(readers[1]!, {}, async (page) => {
    await page.getByRole("button", { name: "Contents" }).press("Enter")
    await page.getByRole("dialog").getByRole("button", { name: "The Stairs" }).press("Enter")
    await page.waitForTimeout(3500)
    expect(await barOpacity(page)).toBe(0)
  }))

test.concurrent("a dialog opened with the mouse doesn't keep the controls up", () =>
  on(readers[1]!, {}, async (page) => {
    await page.getByRole("button", { name: "Contents" }).click()
    await page.getByRole("dialog").waitFor()
    await page.keyboard.press("Escape")
    await page.mouse.move(640, 400)
    await page.waitForTimeout(3500)
    expect(await barOpacity(page)).toBe(0)
  }))

test.concurrent("hiding a commenter moves focus to the way back, only then", () =>
  on(chapter, {}, async (page) => {
    const comments = page.getByRole("button", { name: /comment/i }).first()
    await comments.press("Enter")
    await page.getByRole("button", { name: /^More for the comment by .*Ana/ }).press("Enter")
    await page.getByRole("menuitem", { name: /^Hide comments/ }).press("Enter")
    await page.waitForTimeout(500)
    expect(await focused(page)).toMatch(/^Show comments from .*Ana$/)
    await page.reload()
    await comments.click()
    await page.getByRole("button", { name: /^Show comments from .*Ana/ }).waitFor()
    await page.waitForTimeout(500)
    expect(await focused(page)).not.toMatch(/^Show comments/)
  }))

test.concurrent("a screen chosen in the search palette takes focus", () =>
  on("/", {}, async (page) => {
    await page
      .getByRole("button", { name: /^Search/ })
      .first()
      .press("Enter")
    await page
      .getByRole("dialog")
      .getByRole("option", { name: /Settings/ })
      .first()
      .click()
    await page.waitForURL("**/settings")
    await page.waitForTimeout(500)
    expect(await focused(page)).toBe("main")
  }))

/** Starts keeping what the live regions say that matches `pattern`. Returns what they've said. */
async function listen(page: Page, pattern: string) {
  await page.evaluate((pattern) => {
    const heard: string[] = []
    Object.assign(window, { heard })
    new MutationObserver(() => {
      for (const region of document.querySelectorAll("[role=status]"))
        if (region.textContent.match(pattern) && heard.at(-1) !== region.textContent)
          heard.push(region.textContent)
    }).observe(document.body, { childList: true, subtree: true, characterData: true })
  }, pattern)
  return () => page.evaluate(() => (window as unknown as { heard: string[] }).heard)
}

test.concurrent("a slow screen is announced by its own name", () =>
  on("/shared/chek.test/libraries/1", {}, async (page) => {
    const heard = await listen(page, "Chek$")
    await page.route("https://chek.test/**", async (route) => {
      await new Promise((resolve) => setTimeout(resolve, 1500))
      await route.fallback()
    })
    await page
      .getByRole("link", { name: /Night Ferry/ })
      .first()
      .click()
    await page.waitForTimeout(4000)
    expect(await heard()).toEqual(["Night Ferry · Chek"])
    // Back to the library, whose name takes a moment too.
    await page.goBack()
    await page.waitForTimeout(3500)
    expect(await heard()).toEqual(["Night Ferry · Chek", "Comics · Chek"])
  }))

for (const [from, link, request, title] of [
  ["/shared/chek.test/books/1", /^(Read|Continue)/, /publications\/1\/pages/, "Book didn't open"],
  ["/shared/chek.test/libraries/1", /Night Ferry/, /\/series\/1$/, "Series didn't open"],
  ["/shared/chek.test/series/2", /The Lighthouse/, /publications\/\d+$/, "Book didn't open"],
  [`${site}/series?id=ferry`, /Crossing 2/, /\/content/, "Chapter didn't open"],
] as const) {
  test.concurrent(`a screen that fails is announced as such, from ${screens[from]}`, () =>
    on(from, {}, async (page) => {
      const heard = await listen(page, "Chek$")
      await page.route(request, (route) => route.fulfill({ status: 404, json: {} }))
      await page.getByRole("main").getByRole("link", { name: link }).first().click()
      await page.getByRole("alert").first().waitFor()
      await page.waitForTimeout(1500)
      expect(await heard()).toEqual([`${title} · Chek`])
    }))
}

for (const [path, request, says, never] of [
  ["/shared/chek.test/series/1", /continue-reading/, /place .* couldn't be/, "Start Reading"],
  ["/admin/extensions", /v1\/settings/, /answered 500/, "Let people add any repository"],
  ["/admin/settings", /v1\/server$/, /Couldn't load/, "…"],
  [
    chapter,
    /order=asc.*offset|offset.*order=asc|chapters\?.*limit=100/,
    /answered 500/,
    "Loading…",
  ],
] as const) {
  test.concurrent(`a failed request is said, not guessed at: ${screens[path]}`, () =>
    on(path, {}, async (page) => {
      await page.route(request, (route) => route.fulfill({ status: 500, json: {} }))
      if (path === chapter) await page.getByRole("button", { name: "Chapters" }).press("Enter")
      else await page.reload()
      await page.getByText(says).first().waitFor()
      expect(await page.getByText(never, { exact: true }).filter({ visible: true }).count()).toBe(0)
    }))
}

for (const [path, name] of Object.entries(screens)) {
  test.concurrent(`any one failed request leaves the screen up: ${name}`, () =>
    on(path, {}, async (page) => {
      const asked = new Set<string>()
      page.on("request", (request) => {
        if (request.url().startsWith("https://chek.test/")) asked.add(request.url())
      })
      await page.reload({ waitUntil: "networkidle" })
      const broken: string[] = []
      for (const url of asked) {
        const fail = (route: Route) => route.fulfill({ status: 500, json: {} })
        await page.route(url, fail)
        await page.reload({ waitUntil: "networkidle" })
        // What's put in place of a screen that threw.
        if (await page.getByRole("heading", { name: "Couldn't open this" }).count())
          broken.push(url)
        await page.unroute(url, fail)
      }
      expect(broken).toEqual([])
    }))
}

test.concurrent("a reader whose code can't be fetched says so, and opens once it can be", () =>
  on("/shared/chek.test/books/1", {}, async (page) => {
    await page.route(/assets\/Reader-.*\.js/, (route) => route.abort())
    // Kept across the reload that the router tries first.
    await page.addInitScript(() => Object.defineProperty(navigator, "onLine", { value: false }))
    await page
      .getByRole("main")
      .getByRole("link", { name: /^(Read|Continue)/ })
      .first()
      .click()
    await page.getByText("You're offline.").waitFor()
    expect(await violations(page)).toEqual([])
    await page.unroute(/assets\/Reader-.*\.js/)
    await page.evaluate(() => dispatchEvent(new Event("online")))
    await page.getByRole("slider", { name: "Page" }).waitFor()
  }))

for (const path of ["/", "/shared", "/sites", "/search?q=night"]) {
  test.concurrent(`a sign-in that ended is said, with the way back in: ${path}`, () =>
    on(path, {}, async (page) => {
      await page.route("https://chek.test/api/**", (route) =>
        route.request().method() === "OPTIONS"
          ? route.fallback()
          : route.fulfill({
              status: 401,
              headers: { "access-control-allow-origin": "*" },
              json: {},
            }),
      )
      await page.reload()
      await page.getByText("You were signed out of chek.test.").waitFor()
      await page.getByRole("link", { name: "Sign in again" }).click()
      await page.getByLabel(/Password/).waitFor()
    }))
}

test.concurrent("an admin whose sign-in ended is asked for it again, for the same server", () =>
  on("/admin/libraries", {}, async (page) => {
    await page.route(/api\/v1\/libraries/, (route) =>
      route.request().method() === "OPTIONS"
        ? route.fallback()
        : route.fulfill({
            status: 401,
            headers: { "access-control-allow-origin": "*" },
            json: {},
          }),
    )
    await page.reload()
    await page.getByText("You were signed out.").waitFor()
    await page.getByLabel(/Password/).waitFor()
    expect(await violations(page)).toEqual([])
  }))

test.concurrent("a screen named like the last one is announced at once", () =>
  on("/shared/chek.test/series/2", {}, async (page) => {
    const heard = await listen(page, "Chek$")
    await page
      .getByRole("main")
      .getByRole("link", { name: /The Lighthouse/ })
      .first()
      .click()
    await page.waitForTimeout(2000)
    expect(await heard()).toEqual(["The Lighthouse · Chek"])
  }))

for (const [path, next, name] of [
  [chapter, "Next chapter", "Crossing 3"],
  ["/read/chek.test/1", "Next book", "Night Ferry 2"],
] as const) {
  test.concurrent(`reading on says what opened, once: ${screens[path]}`, () =>
    on(path, {}, async (page) => {
      const heard = await listen(page, name)
      await page.getByRole("button", { name: next }).press("Enter")
      await page.waitForTimeout(2500)
      expect(await heard()).toHaveLength(1)
    }))
}

test.concurrent("single-key shortcuts can be turned off", () =>
  on("/settings", {}, async (page) => {
    await page.getByRole("switch", { name: "Single-key shortcuts" }).press("Space")
    await page.keyboard.press("/")
    await page.waitForTimeout(300)
    expect(await page.getByRole("dialog").count()).toBe(0)
    await page.keyboard.press("Control+k")
    await page.getByRole("dialog").waitFor()
  }))

for (const [path, name] of Object.entries(screens)) {
  test.concurrent(`focus shows on every Tab stop: ${name}`, () =>
    on(path, {}, async (page) => {
      const unseen: string[] = []
      const seen = new Set<string>()
      for (let presses = 0; presses < 60; presses++) {
        await page.keyboard.press("Tab")
        const stop = await page.evaluate(() => {
          const element = document.activeElement as HTMLElement
          if (!element || element === document.body) return undefined
          // Focus has gone into the book's own page, where links show it.
          if (element instanceof HTMLIFrameElement) return "inside"
          // Boxes and radios are drawn by the element after their input.
          const drawn = [
            element,
            element.nextElementSibling,
            element.parentElement?.querySelector("[data-focus-visible]"),
          ]
          const shows = drawn.some((node) => {
            if (!node) return false
            const style = getComputedStyle(node)
            return style.outlineStyle !== "none" && parseFloat(style.outlineWidth) >= 2
          })
          const field = element.matches(
            "input[type=text], input[type=url], input[type=password], input[type=search], input:not([type]), textarea",
          )
          const all = [...document.querySelectorAll("*")]
          return {
            key: String(all.indexOf(element)),
            name: element.outerHTML.slice(0, 120),
            // A field shows its caret and a ring of its own.
            shows: shows || (field && getComputedStyle(element).boxShadow !== "none"),
          }
        })
        if (stop === "inside") continue
        if (!stop || seen.has(stop.key)) break
        seen.add(stop.key)
        if (!stop.shows) unseen.push(stop.name)
      }
      expect(seen.size).toBeGreaterThan(0)
      expect(unseen).toEqual([])
    }))
  // 320 pixels is a 1280-pixel window zoomed to 400%.
  test.concurrent(`nothing runs off a screen zoomed to 400%: ${name}`, () =>
    on(path, { width: 320 }, async (page) => {
      const over = await page.evaluate(
        () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
      )
      expect(over).toBeLessThanOrEqual(0)
    }))
}
