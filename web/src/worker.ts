// The Worker at app.chek.page, called only for an address that's neither a
// built file nor a page a browser is opening: Cloudflare answers those itself.
import { serveFile } from "./files.ts"

export default { fetch: serveFile }
