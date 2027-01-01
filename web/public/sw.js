// Lets Chek open without a connection, as an installed app should. It
// keeps the app's own files only: books, pages and covers are already kept
// by the app in the Cache API, and requests to Chek servers pass through.

// Raised when what may be kept changes, so that activating deletes what an
// older version kept. Version 1 kept a server's answers when the app was
// served by the server itself.
const version = "chek-app-2"
const scope = new URL(self.registration.scope)

// A Chek server that serves this app answers these paths itself, on the
// app's own origin. Its answers belong to whoever is signed in, so they're
// never kept here.
const serverPaths = ["/api", "/opds", "/mcp", "/oauth", "/.well-known", "/health"]

const isServerPath = (pathname) =>
  serverPaths.some((path) => pathname === path || pathname.startsWith(`${path}/`))

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches
      .open(version)
      .then((cache) => cache.add(new Request(scope.href, { cache: "reload" })))
      .then(() => self.skipWaiting()),
  )
})

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches
      .keys()
      .then((names) =>
        Promise.all(
          names
            .filter((name) => name.startsWith("chek-app-") && name !== version)
            .map((name) => caches.delete(name)),
        ),
      )
      .then(() => self.clients.claim()),
  )
})

self.addEventListener("fetch", (event) => {
  const request = event.request
  const url = new URL(request.url)
  if (request.method !== "GET" || url.origin !== scope.origin || !url.href.startsWith(scope.href)) {
    return
  }
  // Anything sent with a token is someone's own, whatever its path.
  if (isServerPath(url.pathname) || request.headers.has("Authorization")) return
  if (request.mode === "navigate" && request.destination === "document") {
    event.respondWith(page(request))
  } else if (url.pathname.startsWith(`${scope.pathname}assets/`)) {
    event.respondWith(kept(request))
  } else {
    event.respondWith(fresh(request))
  }
})

// Only this worker's own cache answers a request. The app keeps covers and
// books in caches of its own, which are read with the account's token and
// must not be served to a plain request for the same address.
const keptCopy = async (request) => (await caches.open(version)).match(request)

// No built file is a page. One in a file's place is what a server gave for
// a file it didn't have.
const isPage = (response) => response.headers.get("Content-Type")?.startsWith("text/html")

// Every address is the same single page, so the latest one is kept for
// opening any address offline. A file opened in a tab of its own, such as
// an icon, isn't that page, and neither is the reader's frame.
async function page(request) {
  try {
    const response = await fetch(request)
    const frame = new URL(request.url).pathname.startsWith(`${scope.pathname}reader-frame/`)
    if (response.ok && isPage(response) && !frame) {
      const cache = await caches.open(version)
      await cache.put(scope.href, response.clone())
    }
    return response
  } catch (error) {
    const cached = await keptCopy(scope.href)
    if (cached) return cached
    throw error
  }
}

// Built scripts and styles are named by their content, so a kept one never
// changes. A page kept in a file's place, here or by the browser, is
// fetched again.
async function kept(request) {
  const cached = await keptCopy(request)
  if (cached && !isPage(cached)) return cached
  let response = await fetch(request)
  if (isPage(response)) response = await fetch(request, { cache: "reload" })
  if (isPage(response)) return new Response(null, { status: 404 })
  if (response.ok) {
    const cache = await caches.open(version)
    await cache.put(request, response.clone())
  }
  return response
}

// Fonts, icons and the reader's frame: from the network, or the kept copy offline.
async function fresh(request) {
  try {
    const response = await fetch(request)
    if (response.ok) {
      const cache = await caches.open(version)
      await cache.put(request, response.clone())
    }
    return response
  } catch (error) {
    const cached = await keptCopy(request)
    if (cached) return cached
    throw error
  }
}
