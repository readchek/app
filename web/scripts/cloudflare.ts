// Prepares Vite's build in dist/ for `cf deploy --prebuilt`: static assets,
// and the small Worker that answers for missing ones (src/worker.ts). `bun scripts/cloudflare.ts demo`
// only writes the headers, for the demo, which wrangler deploys from dist/
// with its Worker (wrangler.demo.jsonc).
import { resolve } from "node:path"
import {
  cleanBuildOutputDir,
  getWorkerBundleDir,
  writeAssets,
  writeRootConfig,
  writeWorkerConfig,
} from "@cloudflare/build-output-utils"
import config from "../cloudflare.config.ts"

const root = resolve(import.meta.dir, "..")
const dist = resolve(root, "dist")

// Vite names scripts and styles by their content, so they never change.
const app = [
  "default-src 'self'",
  "connect-src https:",
  "img-src 'self' blob:",
  "object-src 'none'",
  "base-uri 'none'",
  "form-action 'none'",
  "frame-ancestors 'none'",
].join("; ")

// The book reader's frame shows a publication's own pages. It runs in a
// sandbox of its own origin, takes the book's styles, images and fonts as
// blob URLs, runs only the reader's scripts, and reaches nothing on the
// network. Only this app may frame it. Its scripts' address is written out
// beside 'self', which matches nothing in a sandboxed frame in Safari 26.5
// on iPhone: books there stayed blank.
const domain = Bun.argv[2] === "demo" ? "demo.chek.page" : "app.chek.page"
const frame = [
  "default-src 'none'",
  `script-src 'self' https://${domain}/reader-frame/`,
  "style-src 'unsafe-inline' blob:",
  "img-src blob: data:",
  "font-src blob: data:",
  "media-src blob:",
  "base-uri 'none'",
  "form-action 'none'",
  "frame-ancestors 'self'",
].join("; ")

await Bun.write(
  resolve(dist, "_headers"),
  `/assets/*
  Cache-Control: public, max-age=31536000, immutable

/demo-data/files/*
  Cache-Control: public, max-age=31536000, immutable

/*
  Content-Security-Policy: ${app}
  X-Frame-Options: DENY
  Referrer-Policy: no-referrer
  X-Content-Type-Options: nosniff

/reader-frame/*
  ! Content-Security-Policy
  ! X-Frame-Options
  Content-Security-Policy: ${frame}
`,
)

if (Bun.argv[2] === "demo") process.exit(0)

await cleanBuildOutputDir(root)
await writeRootConfig(root, { accountId: config.accountId }, { isPreview: false, mode: undefined })
const bundle = await Bun.build({
  entrypoints: [resolve(root, "src/worker.ts")],
  outdir: getWorkerBundleDir(root),
  naming: "worker.js",
})
if (!bundle.success) throw new AggregateError(bundle.logs, "The Worker didn't build.")
await writeWorkerConfig({
  root,
  config: config.worker,
  manifest: { type: "partial", mainModule: "worker.js", modules: {} },
})
await writeAssets({ root, sourceDirectory: dist })
