import { createSignal } from "solid-js"

const [announcement, setAnnouncement] = createSignal("")
let timer: ReturnType<typeof setTimeout> | undefined

/** What the live region in the root holds, for screen readers to speak. */
export { announcement }

/**
 * Has a screen reader speak `text` once it's done with what it's saying.
 * Cleared soon after, so saying the same thing again is a change, and so
 * nobody finds stale news when moving through the page.
 */
export function announce(text: string) {
  clearTimeout(timer)
  setAnnouncement(text)
  timer = setTimeout(() => setAnnouncement(""), 3000)
}

/**
 * Focuses what `target` finds if the control that had focus is gone, such
 * as a button that did its job and left the page. Otherwise the next Tab
 * would start again from the top.
 */
export function refocus(target: () => HTMLElement | null | undefined) {
  queueMicrotask(() => {
    const focused = document.activeElement
    if (!focused || focused === document.body || !focused.isConnected) target()?.focus()
  })
}

/**
 * Handlers for a dialog's content that give focus back to whatever had it
 * when the dialog opened. Kobalte only knows a dialog's own trigger, and
 * most of ours are opened by some other button.
 */
export function returnFocus(props: { onOpenAutoFocus?: ((event: Event) => void) | undefined }) {
  let opener: Element | null = null
  return {
    onOpenAutoFocus: (event: Event) => {
      opener = document.activeElement
      props.onOpenAutoFocus?.(event)
    },
    onCloseAutoFocus: () => {
      const back = opener?.isConnected && opener !== document.body ? opener : undefined
      // What it was opened from can be gone, such as something just removed.
      const target = back ?? document.getElementById("main")
      if (target instanceof HTMLElement) target.focus({ preventScroll: true })
    },
  }
}
