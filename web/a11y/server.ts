// A Chek server for the accessibility checks: a small library, a site with
// comments and an admin's settings, all made up here, so the checks need no
// network and always see the same screens. The reading API is the demo's own
// (src/demo/answer.ts); the rest is what the admin panel and account
// settings ask for.

import { deflateSync } from "node:zlib"
import { type Backend, type Catalog, answer } from "../src/demo/answer.ts"
import type { Progress } from "../src/app/client.ts"
import type { Session } from "../src/api.ts"

export const server = "https://chek.test"
const comments = "page.chek.peppercarrot"

const now = "2026-12-01T09:00:00Z"
const user: Session["user"] = {
  id: 1,
  name: "Robin",
  role: "admin",
  libraryIds: [1, 2],
  createdAt: now,
}

/** The session the checks start signed in with. */
export const session: Session = { server, token: "test", user }

function crc(bytes: Uint8Array): number {
  let value = ~0
  for (const byte of bytes) {
    value ^= byte
    for (let bit = 0; bit < 8; bit++) value = (value >>> 1) ^ (value & 1 ? 0xedb88320 : 0)
  }
  return ~value >>> 0
}

/** A plain PNG of one color, the shape of a comic's page. */
function page([red, green, blue]: [number, number, number], width = 200, height = 300): Buffer {
  const chunk = (type: string, data: Uint8Array) => {
    const body = Buffer.concat([Buffer.from(type), data])
    const size = Buffer.alloc(4)
    size.writeUInt32BE(data.length)
    const sum = Buffer.alloc(4)
    sum.writeUInt32BE(crc(body))
    return Buffer.concat([size, body, sum])
  }
  const header = Buffer.alloc(13)
  header.writeUInt32BE(width, 0)
  header.writeUInt32BE(height, 4)
  header.set([8, 2, 0, 0, 0], 8)
  const row = Buffer.alloc(1 + width * 3)
  for (let x = 0; x < width; x++) row.set([red, green, blue], 1 + x * 3)
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    chunk("IHDR", header),
    chunk("IDAT", deflateSync(Buffer.concat(Array.from({ length: height }, () => row)))),
    chunk("IEND", new Uint8Array()),
  ])
}

const colors: [number, number, number][] = [
  [180, 60, 60],
  [60, 120, 180],
  [240, 240, 230],
  [30, 30, 40],
]
const pages = colors.map((color) => page(color))

const text = `# The Lighthouse

A short book for the checks, with a [link to its second chapter](#the-stairs).

${"The lamp turned over the water, and the keeper read on. ".repeat(60)}

## The Stairs

${"There were two hundred and twelve steps, and a book at the top of them. ".repeat(60)}
`

const publication = (id: number, title: string, series: number, format: string) => ({
  id,
  series: { id: series, title: series === 1 ? "Night Ferry" : title },
  title,
  numberLabel: series === 1 ? String(id) : null,
  format,
  pageCount: format === "cbz" ? 4 : null,
  available: true,
  hasCover: id !== 3,
  contributors: [
    { name: "Ada Quill", role: "author" },
    { name: "Ben Ink", role: "colorist" },
  ],
  description: "<p>A ferry crosses the bay at night.</p>",
  publisher: "Harbor Press",
  language: "en",
  published: "2024-05-01",
  readingDirection: "ltr",
})

const publications = [
  publication(1, "Night Ferry 1", 1, "cbz"),
  publication(2, "Night Ferry 2", 1, "cbz"),
  publication(3, "The Lighthouse", 2, "markdown"),
]

const chapters = ["one", "two", "three"].map((id, index) => {
  const release = {
    id,
    title: `Crossing ${index + 1}`,
    number: String(index + 1),
    version: null,
    published: now,
    language: "en",
    releaseGroup: index % 2 ? "Harbor Scans" : "Quay Group",
    official: false,
  }
  return { ...release, releases: [release] }
})

const site = { id: "ferry", title: "The Long Crossing", coverUrl: null, contentRating: "safe" }

const catalog = {
  server: { version: "0.6.0", setupRequired: false },
  user,
  contentRatings: ["safe", "suggestive"],
  libraries: [
    { id: 1, name: "Comics", kind: "folder" },
    { id: 2, name: "Books", kind: "folder" },
  ],
  series: [
    { id: 1, libraryId: 1, title: "Night Ferry", publicationCount: 2, coverPublicationId: 1 },
    { id: 2, libraryId: 2, title: "The Lighthouse", publicationCount: 1, coverPublicationId: null },
  ],
  seriesPublications: { 1: [1, 2], 2: [3] },
  publications: Object.fromEntries(publications.map((item) => [item.id, item])),
  pages: Object.fromEntries(
    [1, 2].map((id) => [
      id,
      pages.map((_, index) => ({ index, mediaType: "image/png", size: null })),
    ]),
  ),
  recent: [3, 2, 1],
  extensions: [
    {
      id: comments,
      name: "Harbor Comics",
      version: "1.0.0",
      repositoryId: 1,
      sites: ["https://harbor.example"],
      languages: ["en"],
      formats: ["images"],
      installedAt: now,
      usable: true,
      update: "1.1.0",
    },
  ],
  available: [
    {
      repositoryId: 1,
      id: comments,
      name: "Harbor Comics",
      version: "1.1.0",
      sites: ["https://harbor.example"],
      languages: ["en"],
      capabilities: [],
      formats: ["images"],
      installedVersion: "1.0.0",
    },
    {
      repositoryId: 1,
      id: "example.quay",
      name: "Quay Books",
      version: "2.0.0",
      sites: ["https://quay.example"],
      languages: ["en"],
      capabilities: [],
      formats: ["epub"],
      installedVersion: null,
    },
  ],
  sites: {
    [comments]: {
      listing: [site],
      series: {
        ferry: {
          ...site,
          summary: `${"A family runs the last night ferry. ".repeat(20)}`,
          contributors: [{ name: "Ada Quill", role: "author" }],
          readingDirection: "ltr",
          status: "ongoing",
          year: 2024,
          tags: ["Drama", "Sea"],
        },
      },
      chapters: { ferry: { items: chapters, chapterCount: 3, preferredGroup: null } },
      contents: Object.fromEntries(
        chapters.map((chapter) => [
          chapter.id,
          {
            format: "images",
            pages: pages.map((_, index) => ({
              index,
              url: `/api/v1/publications/1/pages/${index}`,
            })),
            file: null,
            rights: null,
          },
        ]),
      ),
    },
  },
  files: Object.fromEntries([
    ...[1, 2].flatMap((id) => [
      [`/api/v1/publications/${id}/cover`, { name: "0", type: "image/png" }],
      ...pages.map((_, index) => [
        `/api/v1/publications/${id}/pages/${index}`,
        { name: String(index), type: "image/png" },
      ]),
    ]),
    ["/api/v1/publications/3/file", { name: "text", type: "text/markdown" }],
  ]),
} as unknown as Catalog

const idle = { status: "idle", error: null, finishedAt: now }
const adminLibraries = [
  {
    id: 1,
    name: "Comics",
    kind: "folder",
    path: "/comics",
    // Two files the scan left out, so the list of them is checked too.
    scan: { ...idle, failures: 2 },
    createdAt: now,
  },
  {
    id: 2,
    name: "Books",
    kind: "folder",
    path: "/books",
    scan: { status: "failed", error: "The folder /books isn't there.", finishedAt: now },
    createdAt: now,
  },
  {
    id: 3,
    name: "Harbor Komga",
    kind: "source",
    path: null,
    source: { type: "komga", url: "https://komga.example", libraryIds: [], progressUserId: 1 },
    scan: idle,
    createdAt: now,
  },
]

const reader = { ...user, id: 2, name: "Sam", role: "reader", libraryIds: [1] }

/** What only the admin panel and account settings ask for. */
const extra: Record<string, unknown> = {
  "/libraries": { items: adminLibraries },
  "/libraries/1": adminLibraries[0],
  "/libraries/2": adminLibraries[1],
  "/libraries/3": adminLibraries[2],
  "/libraries/1/scan/failures": {
    items: [
      { path: "Saga/Saga 003.cbz", reason: "the archive is damaged or cut short" },
      { path: "Notes.cbz", reason: "no pages were found in the archive" },
    ],
  },
  "/users": { items: [user, reader] },
  "/server/folders": {
    path: "/",
    parent: null,
    folders: [
      { name: "books", path: "/books" },
      { name: "comics", path: "/comics" },
    ],
    truncated: false,
  },
  "/settings": { allowAnyRepository: false, extensionComments: true },
  "/extension-repositories": {
    items: [
      {
        id: 1,
        url: "https://chek.page/extensions/index.json",
        name: "Chek's extensions",
        allowListed: true,
        usable: true,
        hasCredentials: false,
        extensionCount: 2,
        fetchedAt: now,
        fetchError: null,
        createdAt: now,
      },
    ],
  },
  "/me/sessions": [
    { id: 1, device: "This one", createdAt: now, lastUsedAt: now, expiresAt: now, current: true },
    { id: 2, device: "Robin's iPad", createdAt: now, lastUsedAt: now, expiresAt: now },
  ],
  "/me/identities": [{ provider: "example.com", name: "robin", createdAt: now }],
}

/** A fresh server, with nothing read but what `reading` says. */
export function createServer(reading: Record<string, Progress> = {}) {
  const positions = { ...reading }
  const backend: Backend = {
    catalog,
    positions: {
      all: () => positions,
      save: (id, progress) => void (positions[id] = progress),
    },
    file: async (name) =>
      name === "text"
        ? new Response(text, { headers: { "Content-Type": "text/markdown" } })
        : new Response(new Uint8Array(pages[Number(name)]!), {
            headers: { "Content-Type": "image/png" },
          }),
  }
  return (request: Request): Promise<Response> => {
    const path = new URL(request.url).pathname.replace(/^\/api\/v1/, "")
    if (request.method === "GET" && path in extra)
      return Promise.resolve(Response.json(extra[path]))
    return answer(request, backend)
  }
}

/** Partway through the first comic, so Continue Reading has something on it. */
export const reading: Record<string, Progress> = {
  1: {
    revision: 1,
    locator: {
      href: "page-2",
      type: "image/png",
      locations: { position: 2, progression: 0.25, totalProgression: 0.25 },
    },
    device: "Robin's iPad",
    updatedAt: now,
  },
}
