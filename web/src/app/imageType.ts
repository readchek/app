// What kind of picture some bytes are, told from the bytes themselves.
//
// A server chooses the Content-Type it answers with, and a browser that
// opens an object URL believes the type its blob carries. A picture typed
// `image/svg+xml` or `text/html` would open as a document of the app's own
// origin, where its scripts could read every account's token. So the type
// a server sent is never kept: a picture gets a type from this short list,
// or one no browser opens as a page. An `<img>` reads the format from the
// bytes too, so pictures in other formats still show.

const unknown = "application/octet-stream"

function starts(bytes: Uint8Array, at: number, text: string): boolean {
  if (bytes.length < at + text.length) return false
  for (let index = 0; index < text.length; index += 1) {
    if (bytes[at + index] !== text.charCodeAt(index)) return false
  }
  return true
}

/** The type of the picture that starts with `bytes`: JPEG, PNG, WebP, AVIF or GIF, else `application/octet-stream`. */
export function imageType(bytes: Uint8Array): string {
  if (bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return "image/jpeg"
  if (starts(bytes, 0, "\x89PNG\r\n\x1a\n")) return "image/png"
  if (starts(bytes, 0, "GIF87a") || starts(bytes, 0, "GIF89a")) return "image/gif"
  if (starts(bytes, 0, "RIFF") && starts(bytes, 8, "WEBP")) return "image/webp"
  if (starts(bytes, 4, "ftyp")) {
    // The brands an ISO file claims: the major one at 8, then, after its
    // version, the compatible ones to the end of the box.
    const size = ((bytes[0]! << 24) | (bytes[1]! << 16) | (bytes[2]! << 8) | bytes[3]!) >>> 0
    const end = Math.min(size, bytes.length)
    for (let at = 8; at + 4 <= end; at += at === 8 ? 8 : 4) {
      if (starts(bytes, at, "avif") || starts(bytes, at, "avis")) return "image/avif"
    }
  }
  return unknown
}

// Enough for every signature above, and the brands of a long `ftyp` box.
const head = 64

/** The same bytes, typed by what they are rather than by what the server called them. */
export async function typedImage(blob: Blob): Promise<Blob> {
  const type = imageType(new Uint8Array(await blob.slice(0, head).arrayBuffer()))
  return blob.type === type ? blob : new Blob([blob], { type })
}
