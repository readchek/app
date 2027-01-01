import { Show, createSignal, onCleanup, onMount } from "solid-js"
import { cn } from "../lib/cn.ts"
import type { Account } from "./accounts.ts"
import { loadImage } from "./images.ts"

// Covers shown lately, as object URLs by token and path. A long grid draws
// only the rows near the screen, so scrolling back builds a cover again;
// from here it shows at once instead of fading in a second time.
const recent = new Map<string, string>()
const recentLimit = 600

function remember(key: string, url: string) {
  recent.set(key, url)
  for (const [old, oldURL] of recent) {
    if (recent.size <= recentLimit) break
    recent.delete(old)
    // An image already on the page keeps showing after its URL is revoked.
    URL.revokeObjectURL(oldURL)
  }
}

/** A cover filling a 2:3 frame, so shelves and grids line up, with a quiet
    stand-in while it loads or when there isn't one. It loads only once
    it's near the screen. After the iOS app's CoverView. */
export function Cover(props: { account: Account; path?: string; title: string; class?: string }) {
  let frame: HTMLDivElement | undefined
  const key = props.path && `${props.account.token}\n${props.path}`
  const kept = key ? recent.get(key) : undefined
  const [src, setSrc] = createSignal(kept)
  const [phase, setPhase] = createSignal<"waiting" | "loaded" | "missing">(
    props.path ? "waiting" : "missing",
  )

  onMount(() => {
    const path = props.path
    if (!path || !frame || !key || kept) return
    let live = true
    const load = () =>
      loadImage(props.account, path).then(
        (blob) => {
          if (!live) return
          const url = URL.createObjectURL(blob)
          remember(key, url)
          setSrc(url)
        },
        () => {
          if (!live) return
          setPhase("missing")
          // One that failed for want of a connection comes once it's back.
          addEventListener("online", load, { once: true })
        },
      )
    const observer = new IntersectionObserver(
      (entries) => {
        if (!entries.some((entry) => entry.isIntersecting)) return
        observer.disconnect()
        void load()
      },
      { rootMargin: "300px" },
    )
    observer.observe(frame)
    onCleanup(() => {
      live = false
      removeEventListener("online", load)
      observer.disconnect()
    })
  })

  return (
    <div
      ref={(element) => (frame = element)}
      class={cn(
        "relative aspect-[2/3] w-full overflow-hidden rounded-md bg-muted",
        // A hairline keeps white covers from melting into the page. It's a
        // border, not a shadow: Safari repaints shadows as a page scrolls,
        // and a shelf of them makes scrolling stutter.
        "after:pointer-events-none after:absolute after:inset-0 after:rounded-md after:border after:border-foreground/10",
        props.class,
      )}
      aria-hidden="true"
    >
      <Show when={phase() === "missing"}>
        <p class="absolute inset-0 flex items-center justify-center p-2.5 text-center text-[13px] leading-snug text-muted-foreground [overflow-wrap:anywhere]">
          <span class="line-clamp-4">{props.title}</span>
        </p>
      </Show>
      <Show when={src()}>
        <img
          src={src()}
          alt=""
          decoding="async"
          class={cn(
            "size-full object-cover",
            // A cover shown before appears at once; a new one fades in.
            !kept && "transition-opacity duration-200",
            phase() === "loaded" ? "opacity-100" : "opacity-0",
          )}
          onLoad={() => setPhase("loaded")}
          onError={() => setPhase("missing")}
        />
      </Show>
    </div>
  )
}
