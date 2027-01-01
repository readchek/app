// The parts of the Chek server API the admin panel uses, beside the sign-in
// calls in ../api.ts. Shapes follow the server's openapi.yaml.

import { ApiError, type Role, type Session, type User, request, sentence } from "../api.ts"

export type ServerInfo = { version: string; setupRequired: boolean }

export type ScanState = {
  status: "idle" | "scanning" | "failed"
  error: string | null
  finishedAt: string | null
  /** How many files the last scan couldn't read. Absent from servers that don't count them. */
  failures?: number
}

/** A file a scan left out, and the server's reason. */
export type ScanFailure = { path: string; reason: string }

export type ScanFailurePage = { items: ScanFailure[]; nextCursor?: string }

export type Library = {
  id: number
  name: string
  kind: "folder" | "source"
  path: string | null
  source?: {
    type: "komga" | "kavita" | "extension"
    url?: string
    libraryIds?: string[]
    extensionId?: string
    progressUserId?: number
  }
  scan: ScanState
  createdAt: string
}

export type Folder = { name: string; path: string }

export type FolderList = {
  path: string
  parent: string | null
  folders: Folder[]
  truncated: boolean
}

export type Credentials =
  | { type: "bearer"; token: string }
  | { type: "basic"; username: string; password: string }
  | { type: "header"; name: string; value: string }

export type Repository = {
  id: number
  url: string
  name: string | null
  allowListed: boolean
  usable: boolean
  hasCredentials: boolean
  extensionCount: number
  fetchedAt: string | null
  fetchError: string | null
  createdAt: string
}

export type Settings = {
  allowAnyRepository: boolean
  /** Absent from servers before readers' comments. */
  extensionComments?: boolean
}

/** A Komga server and its account: an API key, or a name and password. */
export type KomgaSource = {
  url: string
  apiKey?: string
  username?: string
  password?: string
  writeProgress: boolean
}

export type KavitaSource = { url: string; apiKey: string; writeProgress: boolean }

export type NewLibrary =
  | { name: string; path: string }
  | { name: string; komga: KomgaSource }
  | { name: string; kavita: KavitaSource }

const auth = (session: Session) => ({ token: session.token })

export function serverInfo(server: string): Promise<ServerInfo> {
  return request<ServerInfo>(server, "/api/v1/server")
}

export async function setUp(
  server: string,
  setupToken: string,
  name: string,
  password: string,
): Promise<Session> {
  const session = await request<{ token: string; user: User }>(server, "/api/v1/setup", {
    method: "POST",
    body: { setupToken, name, password },
  })
  return { server, token: session.token, user: session.user }
}

export async function libraries(session: Session): Promise<Library[]> {
  const body = await request<{ items: Library[] }>(
    session.server,
    "/api/v1/libraries",
    auth(session),
  )
  return body.items
}

export function library(session: Session, id: number): Promise<Library> {
  return request<Library>(session.server, `/api/v1/libraries/${id}`, auth(session))
}

/** How much a scan has found so far. `more` when the library has more series than one page lists. */
export type LibraryContents = { books: number; series: number; more: boolean }

export async function libraryContents(session: Session, id: number): Promise<LibraryContents> {
  // Five pages count a thousand series exactly; past that the screen says
  // "more than" rather than holding up on a very large library.
  let books = 0
  let series = 0
  let cursor: string | undefined
  for (let page = 0; page < 5; page++) {
    const query = new URLSearchParams({ limit: "200", ...(cursor ? { cursor } : {}) })
    const body = await request<{ items: { publicationCount: number }[]; nextCursor?: string }>(
      session.server,
      `/api/v1/libraries/${id}/series?${query}`,
      auth(session),
    )
    books += body.items.reduce((sum, one) => sum + one.publicationCount, 0)
    series += body.items.length
    cursor = body.nextCursor
    if (!cursor) break
  }
  // A full last page comes with a cursor too, so "more" is only said once
  // one more series is seen.
  let more = false
  if (cursor) {
    const query = new URLSearchParams({ limit: "1", cursor })
    const next = await request<{ items: unknown[] }>(
      session.server,
      `/api/v1/libraries/${id}/series?${query}`,
      auth(session),
    )
    more = next.items.length > 0
  }
  return { books, series, more }
}

export function addLibrary(session: Session, library: NewLibrary): Promise<Library> {
  return request<Library>(session.server, "/api/v1/libraries", {
    ...auth(session),
    method: "POST",
    body: library,
  })
}

/** Changes what's sent and leaves the rest. Servers up to 0.7.0 take only the name. */
export function updateLibrary(
  session: Session,
  id: number,
  changes: { name?: string; path?: string; komga?: KomgaSource; kavita?: KavitaSource },
): Promise<Library> {
  return request<Library>(session.server, `/api/v1/libraries/${id}`, {
    ...auth(session),
    method: "PATCH",
    body: changes,
  })
}

/** What became of an upload: read, already there, or waiting for a scan to end. */
export type Uploaded = "added" | "there" | "queued"

/**
 * Sends a file to a folder library. `fetch` can't say how much of a body has
 * gone, which a large comic needs, so this is the one call made without it.
 */
export function uploadFile(
  session: Session,
  id: number,
  path: string,
  file: File,
  progress: (sent: number) => void,
  signal: AbortSignal,
): Promise<Uploaded> {
  return new Promise((resolve, reject) => {
    const sending = new XMLHttpRequest()
    const at = path.split("/").map(encodeURIComponent).join("/")
    sending.open("PUT", `${session.server}/api/v1/libraries/${id}/files/${at}`)
    sending.setRequestHeader("Authorization", `Bearer ${session.token}`)
    sending.setRequestHeader("Content-Type", "application/octet-stream")
    sending.upload.onprogress = (event) => progress(event.loaded / (event.total || 1))
    sending.onload = () => {
      switch (sending.status) {
        case 200:
          return resolve("there")
        case 201:
          return resolve("added")
        case 202:
          return resolve("queued")
      }
      reject(uploadError(sending.status, sending.responseText))
    }
    sending.onerror = () => reject(new ApiError("The connection to your Chek server dropped.", 0))
    sending.onabort = () => reject(new DOMException("Stopped", "AbortError"))
    signal.addEventListener("abort", () => sending.abort())
    sending.send(file)
  })
}

/** An upload's refusal, which may come from a proxy in front of the server. */
function uploadError(status: number, answer: string): ApiError {
  let body: { code?: string; message?: string } = {}
  try {
    body = JSON.parse(answer) as typeof body
  } catch {
    // A proxy's page, or nothing.
  }
  if (body.message) return new ApiError(sentence(body.message), status, body.code, body)
  return new ApiError(
    status === 413
      ? "The file is larger than a proxy in front of your Chek server lets through."
      : `The server answered ${status}.`,
    status,
  )
}

export function deleteLibrary(session: Session, id: number): Promise<void> {
  return request(session.server, `/api/v1/libraries/${id}`, { ...auth(session), method: "DELETE" })
}

export function scanLibrary(session: Session, id: number): Promise<void> {
  return request(session.server, `/api/v1/libraries/${id}/scan`, {
    ...auth(session),
    method: "POST",
  })
}

/** How many files a library's scans can ask for at a time. */
export const SCAN_FAILURE_PAGE = 50

/**
 * One page of the files a library's last scan couldn't read. A server from
 * before it kept them has no such route, which reads as none.
 */
export async function scanFailures(
  session: Session,
  id: number,
  cursor?: string,
): Promise<ScanFailurePage> {
  const query = new URLSearchParams({ limit: String(SCAN_FAILURE_PAGE) })
  if (cursor) query.set("cursor", cursor)
  try {
    const page = await request<Partial<ScanFailurePage>>(
      session.server,
      `/api/v1/libraries/${id}/scan/failures?${query}`,
      auth(session),
    )
    return { items: page.items ?? [], nextCursor: page.nextCursor || undefined }
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return { items: [] }
    throw error
  }
}

export function folders(session: Session, path?: string): Promise<FolderList> {
  const query = path ? `?${new URLSearchParams({ path })}` : ""
  return request<FolderList>(session.server, `/api/v1/server/folders${query}`, auth(session))
}

export async function users(session: Session): Promise<User[]> {
  const body = await request<{ items: User[] }>(session.server, "/api/v1/users", auth(session))
  return body.items
}

export function createUser(
  session: Session,
  user: { name: string; password: string; role: Role; libraryIds: number[] },
): Promise<User> {
  return request<User>(session.server, "/api/v1/users", {
    ...auth(session),
    method: "POST",
    body: user,
  })
}

export function updateUser(
  session: Session,
  id: number,
  changes: { password?: string; role?: Role; libraryIds?: number[] },
): Promise<User> {
  return request<User>(session.server, `/api/v1/users/${id}`, {
    ...auth(session),
    method: "PATCH",
    body: changes,
  })
}

export function deleteUser(session: Session, id: number): Promise<void> {
  return request(session.server, `/api/v1/users/${id}`, { ...auth(session), method: "DELETE" })
}

export function changePassword(
  session: Session,
  currentPassword: string,
  newPassword: string,
): Promise<void> {
  return request(session.server, "/api/v1/me/password", {
    ...auth(session),
    method: "PUT",
    body: { currentPassword, newPassword },
  })
}

export async function repositories(session: Session): Promise<Repository[]> {
  const body = await request<{ items: Repository[] }>(
    session.server,
    "/api/v1/extension-repositories",
    auth(session),
  )
  return body.items
}

export function addRepository(
  session: Session,
  url: string,
  credentials?: Credentials,
): Promise<Repository> {
  return request<Repository>(session.server, "/api/v1/extension-repositories", {
    ...auth(session),
    method: "POST",
    body: credentials ? { url, credentials } : { url },
  })
}

export function refreshRepository(session: Session, id: number): Promise<Repository> {
  return request<Repository>(session.server, `/api/v1/extension-repositories/${id}/refresh`, {
    ...auth(session),
    method: "POST",
  })
}

export function deleteRepository(session: Session, id: number): Promise<void> {
  return request(session.server, `/api/v1/extension-repositories/${id}`, {
    ...auth(session),
    method: "DELETE",
  })
}

export function settings(session: Session): Promise<Settings> {
  return request<Settings>(session.server, "/api/v1/settings", auth(session))
}

export function updateSettings(session: Session, changes: Partial<Settings>): Promise<Settings> {
  return request<Settings>(session.server, "/api/v1/settings", {
    ...auth(session),
    method: "PUT",
    body: changes,
  })
}
