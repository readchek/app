// Temporary: opens the book reader in real Safari under each frame policy.
import { existsSync, readFileSync } from "node:fs"
const dist = "web/node_modules/@readchek/reader/Web/dist/"
const frame = (x: string) => `default-src 'none'; script-src 'self'${x}; style-src 'unsafe-inline' blob:; img-src blob: data:; font-src blob: data:; media-src blob:; base-uri 'none'; form-action 'none'; frame-ancestors 'self'`
const origin = "http://localhost:28331"
const main = `import {BookView,defaultBookPreferences} from "/dist/index.js";
const files={"c1.xhtml":{type:"application/xhtml+xml",text:'<html xmlns="http://www.w3.org/1999/xhtml"><head><title>t</title><script>parent.postMessage({ran:"inline"},"*")</script></head><body><p>hello book</p><img src="x" onerror="parent.postMessage({ran:&quot;onerror&quot;},&quot;*&quot;)"/></body></html>'}};
window.heard={shown:0,errors:[],ran:[]};addEventListener("message",e=>e.data.ran&&heard.ran.push(e.data.ran));
new BookView(document.getElementById("book"),{metadata:{title:"T",authors:[],language:"en",readingProgression:"ltr"},readingOrder:[{href:"c1.xhtml",type:files["c1.xhtml"].type,fixed:false,positions:1}],toc:[],positionCount:1,resource:async p=>new Blob([files[p].text],{type:files[p].type}),has:p=>p in files,typeOf:p=>files[p].type,indexOf:()=>0},{error:e=>heard.errors.push(String(e)),location:()=>heard.shown++},{frameUrl:"/dist/frame/frame.html"+location.search,preferences:defaultBookPreferences},null)`
let extra = ""
let hits: string[] = []
Bun.serve({ port: 28331, fetch(q) {
  const u = new URL(q.url).pathname
  if (u === "/") return new Response('<!doctype html><div id="book" style="position:fixed;top:0;left:0;right:0;bottom:0"></div><script type="module" src="/main.js"></script>', { headers: { "content-type": "text/html", "cache-control": "no-store" } })
  if (u === "/main.js") return new Response(main, { headers: { "content-type": "text/javascript", "cache-control": "no-store" } })
  const f = dist + u.replace("/dist/", "")
  if (!existsSync(f)) return new Response("", { status: 404 })
  const headers: Record<string, string> = { "content-type": f.endsWith("html") ? "text/html" : "text/javascript", etag: '"a"', "cache-control": "public, max-age=0, must-revalidate" }
  if (u.includes("/frame/")) headers["content-security-policy"] = frame(extra)
  const kept = q.headers.get("if-none-match")
  if (u.endsWith("frame.html")) hits.push(kept ? "304" : "200")
  return kept ? new Response(null, { status: 304, headers }) : new Response(readFileSync(f), { headers })
} })
const driver = Bun.spawn(["safaridriver", "-p", "28400"], { stdout: "inherit", stderr: "inherit" })
for (let i = 0; i < 60 && !(await fetch("http://localhost:28400/status").then((r) => r.ok, () => false)); i++) await Bun.sleep(1000)
const ask = async (path: string, body?: unknown, method = "POST") => {
  const r = await fetch(`http://localhost:28400/session${path}`, { method, body: body ? JSON.stringify(body) : undefined, headers: { "content-type": "application/json" } })
  const { value } = (await r.json()) as any
  if (!r.ok) throw new Error(JSON.stringify(value))
  return value
}
const s = await ask("", { capabilities: { alwaysMatch: { browserName: "safari", platformName: "iOS", "safari:useSimulator": true, "safari:deviceUDID": process.env.UDID } } })
console.log("Safari", s.capabilities.browserVersion)
const base = `/${s.sessionId}`
const js = (script: string) => ask(`${base}/execute/sync`, { script, args: [] })
await ask(`${base}/url`, { url: "https://demo.chek.page/" })
await Bun.sleep(8000)
await js(`document.querySelector('a[href="/read/demo.chek.page/54"]').click()`)
await Bun.sleep(12000)
console.log("address, live https site", await js("return location.href + ' frames ' + document.querySelectorAll('iframe').length"))
for (const el of await ask(`${base}/elements`, { using: "css selector", value: "iframe" })) {
  await ask(`${base}/frame`, { id: el })
  console.log("address, frame", await js("return JSON.stringify([document.body.innerText.slice(0,80), !!window.chekReader])"))
  await ask(`${base}/frame/parent`, {})
}
process.exit(0)
