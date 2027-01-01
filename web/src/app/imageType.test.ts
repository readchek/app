import { expect, test } from "bun:test"
import { imageType, typedImage } from "./imageType.ts"

const bytes = (text: string) => Uint8Array.from(text, (character) => character.charCodeAt(0))

test("names the pictures it knows by their first bytes", () => {
  expect(imageType(bytes("\xff\xd8\xff\xe0\x00\x10JFIF"))).toBe("image/jpeg")
  expect(imageType(bytes("\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR"))).toBe("image/png")
  expect(imageType(bytes("GIF89a\x01\x00\x01\x00"))).toBe("image/gif")
  expect(imageType(bytes("RIFF\x24\x00\x00\x00WEBPVP8 "))).toBe("image/webp")
  expect(imageType(bytes("\x00\x00\x00\x1cftypavif\x00\x00\x00\x00avifmif1miaf"))).toBe(
    "image/avif",
  )
  // An AVIF may lead with another brand and list avif among the compatible ones.
  expect(imageType(bytes("\x00\x00\x00\x1cftypmif1\x00\x00\x00\x00miafavifMA1B"))).toBe(
    "image/avif",
  )
})

test("calls everything else plain bytes", () => {
  const svg = '<svg xmlns="http://www.w3.org/2000/svg"><script>alert(1)</script></svg>'
  expect(imageType(bytes(svg))).toBe("application/octet-stream")
  expect(imageType(bytes("<!doctype html><script>alert(1)</script>"))).toBe(
    "application/octet-stream",
  )
  expect(imageType(bytes("\x00\x00\x00\x18ftypmp42\x00\x00\x00\x00isommp42"))).toBe(
    "application/octet-stream",
  )
  // A brand past the end of the box isn't one the file claims.
  expect(imageType(bytes("\x00\x00\x00\x10ftypmp42\x00\x00\x00\x00avif"))).toBe(
    "application/octet-stream",
  )
  expect(imageType(bytes("RIFF\x24\x00\x00\x00WAVEfmt "))).toBe("application/octet-stream")
  expect(imageType(new Uint8Array())).toBe("application/octet-stream")
})

test("drops the type a server chose", async () => {
  const svg = new Blob(["<svg xmlns='http://www.w3.org/2000/svg'/>"], { type: "image/svg+xml" })
  const typed = await typedImage(svg)
  expect(typed.type).toBe("application/octet-stream")
  expect(await typed.text()).toBe(await svg.text())

  const png = new Blob([bytes("\x89PNG\r\n\x1a\n\x00\x00\x00\rIHDR")], { type: "text/html" })
  expect((await typedImage(png)).type).toBe("image/png")
})
