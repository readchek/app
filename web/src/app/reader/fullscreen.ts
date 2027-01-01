import { createSignal } from "solid-js"

const [filled, setFilled] = createSignal(document.fullscreenElement !== null)
document.addEventListener("fullscreenchange", () => setFilled(document.fullscreenElement !== null))

/** Whether Chek fills the screen, with the browser's own bars away. */
export { filled as isFullScreen }

/** Whether the browser lets a page fill the screen. Safari on iPhone doesn't. */
export const canFillScreen = document.fullscreenEnabled

/** Fills the screen with Chek, or gives the browser's bars back. */
export function toggleFullScreen() {
  // The whole page rather than the reader alone, so menus and dialogs,
  // which are drawn beside it, still show.
  const change = filled()
    ? document.exitFullscreen()
    : document.documentElement.requestFullscreen({ navigationUI: "hide" })
  // Refused, such as by a browser's settings: nothing changes.
  void change.catch(() => {})
}

/** Gives the browser's bars back on the way out of the reader. */
export function leaveFullScreen() {
  if (filled()) void document.exitFullscreen().catch(() => {})
}
