export type Env = { ASSETS: { fetch(request: Request): Promise<Response> } }

const folders = /^\/(assets|demo-data|pdfjs|reader-frame)\//

/**
 * Answers 404 for a missing file of the build, and the app's page for
 * every other address, each being one of the app's screens. While a
 * release spreads, a page can ask for a file its version doesn't have yet.
 * Given the app's page instead, the browser would keep that as the file.
 */
export async function serveFile(request: Request, env: Env): Promise<Response> {
  if (folders.test(new URL(request.url).pathname)) {
    return new Response("There's no such file.", {
      status: 404,
      headers: { "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" },
    })
  }
  return env.ASSETS.fetch(request)
}
