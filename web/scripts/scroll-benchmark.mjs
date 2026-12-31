// Measures the library screen on a big library: time to scroll to the end,
// elements on the page, memory, frame pacing once everything is loaded, and
// how long Back to the list takes. BROWSER=firefox or BROWSER=webkit runs it
// there instead of Chromium, without the memory and layout numbers, which
// only Chromium reports.
//
// It needs Playwright, which isn't a dependency of this app, and a Chek
// server that serves this app's `build:server` build (CHEK_WEB_DIR) with a
// large library. readchek/chek's `chek-bench --items 10000 --series-size 1`
// writes one where every file is its own series.
//
//   node scripts/scroll-benchmark.mjs http://127.0.0.1:8080 <session token> <library id> [report.json]
import { writeFileSync } from "node:fs"
import * as playwright from "playwright"

const [base, token, library, out] = process.argv.slice(2)
const engine = process.env.BROWSER ?? "chromium"
const browser = await playwright[engine].launch()
const context = await browser.newContext({ viewport: { width: 1280, height: 800 } })
await context.addInitScript(
  ([server, token]) => {
    localStorage.setItem(
      "chek.accounts",
      JSON.stringify([
        {
          server,
          token,
          user: { id: 1, name: "admin", role: "admin", libraryIds: [], createdAt: "" },
        },
      ]),
    )
  },
  [base, token],
)
const page = await context.newPage()
const cdp = engine === "chromium" ? await context.newCDPSession(page) : undefined
await cdp?.send("Performance.enable")
const metrics = async () => {
  if (!cdp) return { elements: await page.evaluate(() => document.querySelectorAll("*").length) }
  await cdp.send("HeapProfiler.collectGarbage")
  const m = Object.fromEntries(
    (await cdp.send("Performance.getMetrics")).metrics.map((x) => [x.name, x.value]),
  )
  return {
    nodes: m.Nodes,
    heapMB: +(m.JSHeapUsedSize / 1e6).toFixed(1),
    layoutS: +m.LayoutDuration.toFixed(2),
    styleS: +m.RecalcStyleDuration.toFixed(2),
    scriptS: +m.ScriptDuration.toFixed(2),
    taskS: +m.TaskDuration.toFixed(2),
  }
}
const host = new URL(base).host
const url = `${base}/shared/${host}/libraries/${library}`
let requests = 0,
  covers = 0
page.on("request", (r) => {
  if (r.url().includes("/api/v1/")) {
    requests++
    if (r.url().includes("/cover")) covers++
  }
})
let loaded = 0,
  done = false
page.on("response", async (r) => {
  if (!/\/libraries\/\d+\/series/.test(r.url())) return
  const body = await r.json().catch(() => null)
  if (!body) return
  loaded += body.items.length
  if (!body.nextCursor) done = true
})
const result = { browser: `${engine} ${browser.version()}` }
let t = Date.now()
await page.goto(url)
await page.waitForSelector('a[href*="/series/"]')
result.firstCardsMs = Date.now() - t
result.atStart = await metrics()
// Scroll to the end as fast as pages arrive.
t = Date.now()
while (!done) {
  await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight))
  await page.waitForTimeout(20)
  if (Date.now() - t > 400000) break
}
await page.waitForTimeout(500)
const cards = loaded
result.cards = cards
result.scrollToEndS = +((Date.now() - t - 500) / 1000).toFixed(1)
result.cardsOnPage = await page.locator('a[href*="/series/"]').count()
result.pageHeight = await page.evaluate(() => document.documentElement.scrollHeight)
result.apiRequests = requests
result.coverRequests = covers
result.atEnd = await metrics()
// Frame pacing while wheeling back up through the loaded grid.
await page.mouse.move(640, 400)
const frames = page.evaluate(
  () =>
    new Promise((resolve) => {
      const gaps = []
      let last = performance.now()
      const stop = last + 6000
      const tick = (now) => {
        gaps.push(now - last)
        last = now
        if (now < stop) requestAnimationFrame(tick)
        else resolve(gaps)
      }
      requestAnimationFrame(tick)
    }),
)
for (let i = 0; i < 110; i++) {
  await page.mouse.wheel(0, -1500)
  await page.waitForTimeout(50)
}
const gaps = (await frames).sort((a, b) => a - b)
result.wheel = {
  frames: gaps.length,
  p50Ms: +gaps[Math.floor(gaps.length / 2)].toFixed(1),
  p95Ms: +gaps[Math.floor(gaps.length * 0.95)].toFixed(1),
  maxMs: +gaps[gaps.length - 1].toFixed(1),
  over50Ms: gaps.filter((g) => g > 50).length,
}
result.afterWheel = await metrics()
// Open a series and come back: the list is shown again from what it kept.
await page.evaluate(() => window.scrollTo(0, document.documentElement.scrollHeight / 2))
await page.waitForTimeout(500)
const card = page
  .locator('a[href*="/series/"]')
  .nth(Math.floor((await page.locator('a[href*="/series/"]').count()) / 2))
result.scrollYBeforeOpen = await page.evaluate(() => Math.round(scrollY))
const opened = await card.getAttribute("href")
await card.click()
await page.waitForURL(/\/series\//)
await page.waitForTimeout(1000)
t = Date.now()
await page.goBack()
await page.waitForSelector(`a[href="${opened}"]`)
await page.evaluate(() => new Promise((r) => requestAnimationFrame(() => requestAnimationFrame(r))))
result.backMs = Date.now() - t
result.cardsAfterBack = await page.locator('a[href*="/series/"]').count()
result.scrollYAfterBack = await page.evaluate(() => Math.round(scrollY))
await page.waitForTimeout(500)
result.scrollYSettled = await page.evaluate(() => Math.round(scrollY))
result.openedCardInView = await page.locator(`a[href="${opened}"]`).evaluate((e) => {
  const r = e.getBoundingClientRect()
  return r.bottom > 0 && r.top < innerHeight
})
result.pageHeightAfterBack = await page.evaluate(() => document.documentElement.scrollHeight)
result.atBack = await metrics()
console.log(JSON.stringify(result, null, 1))
if (out) writeFileSync(out, JSON.stringify(result, null, 1))
await browser.close()
