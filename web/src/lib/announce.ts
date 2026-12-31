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
  // Not at once: the Enter that did the job would press the new control too.
  setTimeout(() => {
    const focused = document.activeElement
    if (!focused || focused === document.body || !focused.isConnected) target()?.focus()
  })
}

let returning: "key" | "pointer" | undefined

/**
 * Whether focus is being handed back by a closing dialog right now, and
 * whether the keyboard or a pointer had opened it.
 */
export const focusReturns = () => returning

/**
 * Handlers for a dialog's content that give focus back to whatever had it
 * when the dialog opened. Kobalte only knows a dialog's own trigger, and
 * most of ours are opened by some other button.
 */
export function returnFocus(props: { onOpenAutoFocus?: ((event: Event) => void) | undefined }) {
  let opener: Element | null = null
  let screen: string
  let openedByKey = false
  return {
    onOpenAutoFocus: (event: Event) => {
      opener = document.activeElement
      screen = location.pathname
      openedByKey = opener?.matches(":focus-visible") ?? false
      props.onOpenAutoFocus?.(event)
    },
    onCloseAutoFocus: () => {
      // A choice that opened another screen starts at that screen instead.
      const stays = location.pathname === screen && opener?.isConnected
      const back = stays && opener !== document.body ? opener : undefined
      // What it was opened from can be gone, such as something just removed.
      const target = back ?? document.getElementById("main")
      if (!(target instanceof HTMLElement)) return
      returning = openedByKey ? "key" : "pointer"
      target.focus({ preventScroll: true })
      returning = undefined
    },
  }
}
