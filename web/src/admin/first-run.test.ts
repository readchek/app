import { expect, test } from "bun:test"
import { assistantCommands, atLeast } from "../app/settings/assistant.ts"
import { folderError, found, onlyHere } from "./words.ts"

test("a folder the server can't find says where the server looks", () => {
  const said = folderError(
    "Cannot open /Users/me/Comics: No such file or directory (os error 2).",
    "/Users/me/Comics",
  )
  expect(said).toContain("can't find /Users/me/Comics on the server")
  expect(said).toContain("inside the container")
  expect(said).not.toContain("os error")
})

test("other folder errors keep the server's words", () => {
  expect(folderError("/etc/hostname is not a folder.", "/etc/hostname")).toBe(
    "/etc/hostname is not a folder.",
  )
})

test("what a scan found reads as a count", () => {
  expect(found({ books: 1, series: 1, more: false })).toBe("1 book in 1 series")
  expect(found({ books: 5, series: 2, more: false })).toBe("5 books in 2 series")
  expect(found({ books: 4200, series: 1000, more: true })).toMatch(
    /^more than 4.200 books in 1.000 series$/,
  )
})

test("an assistant connects straight to an https server that serves MCP", () => {
  expect(assistantCommands("https://chek.example.org", "0.6.0")).toEqual([
    "claude mcp add --transport http chek https://chek.example.org/mcp",
  ])
})

test("an assistant uses the npm package for plain http, older or unknown servers", () => {
  const local = ["npx -y @readchek/mcp login", "npx -y @readchek/mcp install"]
  expect(assistantCommands("http://192.168.1.20:8080", "0.6.0")).toEqual(local)
  expect(assistantCommands("https://chek.example.org", "0.5.4")).toEqual(local)
  expect(assistantCommands("https://chek.example.org", undefined)).toEqual(local)
})

test("versions compare by number, not by text", () => {
  expect(atLeast("0.10.0", 0, 6)).toBe(true)
  expect(atLeast("1.0.0", 0, 6)).toBe(true)
  expect(atLeast("0.5.9", 0, 6)).toBe(false)
  expect(atLeast("edge", 0, 6)).toBe(false)
})

test("an answer with no body, such as a started scan's 202, isn't read as JSON", async () => {
  const { request } = await import("../api.ts")
  const real = globalThis.fetch
  globalThis.fetch = (async () => new Response(null, { status: 202 })) as unknown as typeof fetch
  try {
    expect(
      await request<void>("http://chek.test", "/api/v1/libraries/1/scan", { method: "POST" }),
    ).toBeUndefined()
  } finally {
    globalThis.fetch = real
  }
})

test("an address that only works on this computer is told apart", () => {
  expect(["http://localhost:8080", "http://127.0.0.1", "http://[::1]:8080"].every(onlyHere)).toBe(
    true,
  )
  expect(["https://chek.example.org", "http://192.168.1.20:8080"].some(onlyHere)).toBe(false)
})
