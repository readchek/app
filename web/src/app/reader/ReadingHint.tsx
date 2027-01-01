import { Show, createSignal, onCleanup } from "solid-js"
import type { Controls } from "./shared.tsx"

const key = "chek.reader.hinted"

function hinted(): boolean {
  try {
    return localStorage.getItem(key) !== null
  } catch {
    // Storage refused: better no hint than one on every book.
    return true
  }
}

/**
 * Shown once, the first time a book opens on a touch screen: where to tap
 * to turn pages and to show the controls, since nothing else says so. With
 * a mouse the controls come to the pointer, so there's nothing to say.
 */
export function ReadingHint(props: { controls: Controls; scrolled: boolean }) {
  const [shown, setShown] = createSignal(false)
  // After the page is there, so the hint explains what's on screen.
  const timer = setTimeout(() => {
    if (hinted() || props.controls.hovering()) return
    props.controls.hide()
    setShown(true)
  }, 1000)
  onCleanup(() => clearTimeout(timer))
  const dismiss = () => {
    try {
      localStorage.setItem(key, "1")
    } catch {
      // It shows again next time.
    }
    setShown(false)
  }
  return (
    <Show when={shown()}>
      <button
        type="button"
        class="absolute inset-0 z-20 flex items-end justify-center bg-black/35 px-8 pb-[calc(7.5rem+env(safe-area-inset-bottom))]"
        onClick={dismiss}
      >
        <span class="rounded-2xl bg-black/80 px-4 py-3 text-center text-[15px] text-white">
          {props.scrolled
            ? "Scroll to read. Tap the middle for controls."
            : "Tap the sides or swipe to turn. Tap the middle for controls."}
          <span class="sr-only"> Dismiss</span>
        </span>
      </button>
    </Show>
  )
}
