// The parts of the Chek server API the web app uses. Requests carry the
// session as a bearer token, never a cookie; see the server's docs/server.md,
// "The web app".

export type Rating = "safe" | "suggestive" | "erotica" | "pornographic"

export const ratings: readonly Rating[] = ["safe", "suggestive", "erotica", "pornographic"]

export type Role = "admin" | "reader"

export type User = {
  id: number
  name: string
  role: Role
  libraryIds: number[]
  createdAt: string
  demo?: boolean
}

export type Session = { server: string; token: string; user: User }

/** Whether this build is the demo, which answers the API itself from a snapshot; see demo/server.ts. */
export const demo = import.meta.env.MODE === "demo"

/** Where the demo lives. The demo build is its own server, at its own address. */
export const demoServer = demo ? location.origin : "https://demo.chek.page"
const device = "Chek on the web"

export class ApiError extends Error {
  constructor(
    message: string,
    readonly status: number,
    readonly code?: string,
    /** The whole error body, for errors that carry more, such as a progress conflict's position. */
    readonly body?: unknown,
  ) {
    super(message)
  }
}

/** The server's address as typed, without a trailing slash, or an error to show. */
export function serverAddress(typed: string): string {
  let url: URL
  try {
    url = new URL(/^[a-z]+:\/\//i.test(typed.trim()) ? typed.trim() : `https://${typed.trim()}`)
  } catch {
    throw new ApiError("Enter your Chek server's address, such as chek.example.com.", 0)
  }
  if (url.protocol !== "https:" && url.protocol !== "http:") {
    throw new ApiError("Enter your Chek server's address, such as chek.example.com.", 0)
  }
  // The address is shown to copy, and put in a command to paste into a
  // terminal, and it may have come from a link rather than from typing. A
  // URL's host and path can hold `;`, `$`, quotes and brackets, which no
  // Chek server's address needs, so one with them is refused.
  const path = url.pathname.replace(/\/+$/, "")
  if (
    !/^(?:[a-z0-9._-]+|\[[0-9a-f:.]+\])$/i.test(url.hostname) ||
    !/^[A-Za-z0-9._~/-]*$/.test(path)
  ) {
    throw new ApiError(
      "Check the address. A Chek server's address has only letters, numbers, dots, dashes, and slashes.",
      0,
    )
  }
  // A page served over https can't reach a server on plain http.
  // Neither has a server at home that's typed by its number in the network,
  // since nobody can have a certificate for one.
  const home =
    !/^https:/i.test(typed.trim()) &&
    /^(?:10|127|192\.168|172\.(?:1[6-9]|2\d|3[01]))\.[\d.]+$/.test(url.hostname)
  if ((url.protocol === "http:" || home) && location.protocol === "https:") {
    throw new ApiError(
      `This page can only reach a server with an https address. Your server has Chek built in, so open http://${url.host}${path} in this browser instead.`,
      0,
    )
  }
  return url.origin + path
}

/** Whether this build is the admin panel the Chek server serves itself, at its own address. */
export const bundled = import.meta.env.MODE === "server"

export async function request<T>(
  server: string,
  path: string,
  init: {
    method?: string
    token?: string
    body?: unknown
    signal?: AbortSignal
    /** Lets the request finish after its page has gone, for a save made on leaving. */
    keepalive?: boolean
  } = {},
): Promise<T> {
  let response: Response
  try {
    response = await fetch(`${server}${path}`, {
      method: init.method ?? "GET",
      cache: "no-store",
      signal: init.signal,
      keepalive: init.keepalive,
      headers: {
        ...(init.token ? { Authorization: `Bearer ${init.token}` } : {}),
        ...(init.body ? { "Content-Type": "application/json" } : {}),
      },
      body: init.body ? JSON.stringify(init.body) : undefined,
    })
  } catch (error) {
    if (error instanceof DOMException && error.name === "AbortError") throw error
    throw unreachable(server)
  }
  if (!response.ok) {
    const body = (await response.json().catch(() => ({}))) as { code?: string; message?: string }
    throw new ApiError(
      body.message
        ? sentence(body.message)
        : response.headers.get("Content-Type")?.startsWith("text/html") && response.status === 404
          ? notChek(server)
          : unexplained(server, response.status),
      response.status,
      body.code,
      body,
    )
  }
  // Some answers have no body, such as 204 and the 202 of a scan that was
  // started; an empty body isn't JSON.
  const text = await response.text()
  try {
    return (text ? JSON.parse(text) : undefined) as T
  } catch {
    // Some other website's page, or a Wi-Fi network's own sign-in page.
    throw new ApiError(notChek(server), response.status)
  }
}

/** What to say when `server` gave no answer at all, which is often this device's own connection. */
export function unreachable(server?: string): ApiError {
  const name = server ? new URL(server).host : "your Chek server"
  return new ApiError(
    navigator.onLine === false
      ? "You're offline. Check your connection and try again."
      : `Couldn't reach ${name}. Check the address and your connection, and that the server is running.`,
    0,
  )
}

const notChek = (server: string) =>
  `${new URL(server).host} answered, but not as a Chek server. Check the address.`

/** What to say about an error answer without words, which isn't from Chek but from something in front of it. */
function unexplained(server: string, status: number): string {
  return [502, 503, 504].includes(status)
    ? `${new URL(server).host} isn't available right now. Try again in a minute. (Error ${status})`
    : `The server answered ${status}.`
}

// The server's messages are lowercase phrases, written to be embedded.
export function sentence(text: string): string {
  return text.charAt(0).toUpperCase() + text.slice(1) + (/[.!?]$/.test(text) ? "" : ".")
}

/** Signs in with a one-time code from the app's link. */
export async function openLink(server: string, code: string): Promise<Session> {
  const session = await request<{ token: string; user: User }>(server, "/api/v1/auth/web-link", {
    method: "POST",
    body: { code, device },
  })
  return withDemo(server, session.token)
}

export async function signIn(server: string, name: string, password: string): Promise<Session> {
  const session = await request<{ token: string; user: User }>(server, "/api/v1/auth/sign-in", {
    method: "POST",
    body: { name, password, device },
  })
  return withDemo(server, session.token)
}

/** Signs in to the demo build's own server, which takes any name. */
export function signInToDemo(): Promise<Session> {
  return signIn(demoServer, "demo", "demo")
}

// Only `/me` says whether the account is a demo.
async function withDemo(server: string, token: string): Promise<Session> {
  return { server, token, user: await request<User>(server, "/api/v1/me", { token }) }
}

export async function signOut(session: Session): Promise<void> {
  await request(session.server, "/api/v1/auth/sign-out", { method: "POST", token: session.token })
}

export async function contentRatings(session: Session, signal?: AbortSignal): Promise<Rating[]> {
  const body = await request<{ contentRatings: Rating[] }>(
    session.server,
    "/api/v1/me/content-ratings",
    { token: session.token, signal },
  )
  return body.contentRatings
}

export async function setContentRatings(session: Session, chosen: Rating[]): Promise<Rating[]> {
  const body = await request<{ contentRatings: Rating[] }>(
    session.server,
    "/api/v1/me/content-ratings",
    { method: "PUT", token: session.token, body: { contentRatings: chosen } },
  )
  return body.contentRatings
}
