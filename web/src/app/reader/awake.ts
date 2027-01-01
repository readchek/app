import { onCleanup } from "solid-js"

// Long enough for the slowest page, short enough that a reader left open
// on a desk doesn't keep its screen lit all night.
const restAfter = 15 * 60 * 1000

/**
 * Keeps the screen on while the reader is used, since reading is looking
 * without touching, which devices take for nobody being there. Returns a
 * function to call when something is read on. Browsers allow it only over
 * https, and can refuse it, such as when the battery is low.
 */
export function createAwake(): () => void {
  let lock: WakeLockSentinel | undefined
  let asking = false
  let closed = false
  let timer: ReturnType<typeof setTimeout> | undefined

  const release = () => {
    void lock?.release().catch(() => {})
    lock = undefined
  }
  const stir = () => {
    clearTimeout(timer)
    timer = setTimeout(release, restAfter)
    void hold()
  }
  const hold = async () => {
    if (closed || asking || document.hidden || (lock && !lock.released)) return
    asking = true
    try {
      const held = await navigator.wakeLock?.request("screen")
      if (closed) void held?.release()
      else lock = held
    } catch {
      // Refused; the screen sleeps as it would anyway.
    } finally {
      asking = false
    }
  }
  // The browser lets go whenever the page is hidden.
  const shown = () => {
    if (!document.hidden) stir()
  }
  document.addEventListener("visibilitychange", shown)
  addEventListener("pointerdown", stir)
  addEventListener("wheel", stir, { passive: true })
  onCleanup(() => {
    closed = true
    clearTimeout(timer)
    release()
    document.removeEventListener("visibilitychange", shown)
    removeEventListener("pointerdown", stir)
    removeEventListener("wheel", stir)
  })
  stir()
  return stir
}
