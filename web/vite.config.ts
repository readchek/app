import { cpSync, existsSync, readFileSync, readdirSync, realpathSync, statSync } from "node:fs"
import { createRequire } from "node:module"
import { dirname, join, resolve } from "node:path"
import { type Plugin, defineConfig } from "vite"
import solid from "vite-plugin-solid"
import tailwindcss from "@tailwindcss/vite"

const require = createRequire(import.meta.url)
const packageDirectory = (name: string) => dirname(require.resolve(`${name}/package.json`))

/** Every file under `directory`, by its path inside it. */
function filesIn(directory: string, prefix = ""): Map<string, string> {
  const files = new Map<string, string>()
  for (const name of readdirSync(directory)) {
    const path = join(directory, name)
    if (statSync(path).isDirectory()) {
      for (const [inner, full] of filesIn(path, `${prefix}${name}/`)) files.set(inner, full)
    } else {
      files.set(`${prefix}${name}`, path)
    }
  }
  return files
}

const types: Record<string, string> = {
  html: "text/html",
  js: "text/javascript",
  mjs: "text/javascript",
  json: "application/json",
  jpg: "image/jpeg",
  png: "image/png",
  webp: "image/webp",
  gif: "image/gif",
  epub: "application/epub+zip",
  pdf: "application/pdf",
  wasm: "application/wasm",
}

// Serves `files` at /`folder`/ in development and copies them into the
// build there, unbundled and unhashed, for code that loads them by name.
function served(folder: string, files: Map<string, string>): Plugin {
  return {
    name: `served-${folder}`,
    configureServer(server) {
      server.middlewares.use(`/${folder}`, (request, response, next) => {
        const path = files.get(
          decodeURIComponent((request.url ?? "").split("?")[0]!.replace(/^\//, "")),
        )
        if (!path) return next()
        response.setHeader(
          "Content-Type",
          types[path.split(".").pop()!] ?? "application/octet-stream",
        )
        response.end(readFileSync(path))
      })
    },
    generateBundle() {
      for (const [name, path] of files) {
        this.emitFile({ type: "asset", fileName: `${folder}/${name}`, source: readFileSync(path) })
      }
    },
  }
}

// Chek Reader, or your own checkout of it after `bun link @readchek/reader`.
const reader = realpathSync(packageDirectory("@readchek/reader"))

// The book reader draws each page in a sandboxed frame that Chek Reader
// ships as plain files.
const readerFrame = new Map(
  [...filesIn(join(reader, "Web/dist/frame"))].filter(([name]) => !name.endsWith(".d.ts")),
)

// What pdf.js fetches when a PDF needs it: character maps and standard fonts
// for one that doesn't embed its fonts, and decoders for scanned pages.
const pdfjs = packageDirectory("pdfjs-dist")
const pdfFiles = new Map([
  ...[...filesIn(join(pdfjs, "cmaps"))].map(([name, path]) => [`cmaps/${name}`, path] as const),
  ...[...filesIn(join(pdfjs, "standard_fonts"))].map(
    ([name, path]) => [`standard_fonts/${name}`, path] as const,
  ),
  ...[...filesIn(join(pdfjs, "wasm"))]
    // The scripting engine for forms, which Chek doesn't run.
    .filter(([name]) => !name.startsWith("quickjs"))
    .map(([name, path]) => [`wasm/${name}`, path] as const),
])

// The demo's snapshot of a server's library, which the demo build answers
// the API from (src/demo/server.ts). It's hundreds of megabytes, so the
// build copies it beside the app as it is rather than through the bundle.
// scripts/demo-data.ts downloads it.
const demoData = resolve(import.meta.dirname, "demo-data")

function demo(): Plugin[] {
  const files = existsSync(demoData) ? filesIn(demoData) : new Map<string, string>()
  let outDir = ""
  return [
    { ...served("demo-data", files), apply: "serve" },
    {
      name: "demo-data-copy",
      apply: "build",
      configResolved(config) {
        outDir = resolve(config.root, config.build.outDir)
      },
      closeBundle() {
        if (!files.has("catalog.json")) {
          throw new Error(
            "The demo needs its library in web/demo-data. Run bun scripts/demo-data.ts.",
          )
        }
        cpSync(join(demoData, "catalog.json"), join(outDir, "demo-data/catalog.json"))
        cpSync(join(demoData, "files"), join(outDir, "demo-data/files"), { recursive: true })
      },
    },
  ]
}

export default defineConfig(({ mode }) => ({
  plugins: [
    solid(),
    tailwindcss(),
    served("reader-frame", readerFrame),
    served("pdfjs", pdfFiles),
    ...(mode === "demo" ? demo() : []),
  ],
  // Vite keeps a bundled copy of each dependency, and wouldn't notice a linked
  // checkout's changes.
  optimizeDeps: { exclude: ["@readchek/reader"], include: ["pdfjs-dist"] },
  server: {
    port: 18358,
    fs: { allow: [".", reader] },
    // `bun run dev:server` is the app as a server bundles it, on its own
    // origin, so a local server needs no CHEK_WEB_ORIGINS.
    ...(mode === "server" && {
      proxy: { "/api": process.env.CHEK_SERVER ?? "http://127.0.0.1:8080" },
    }),
  },
}))
