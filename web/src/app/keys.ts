import { createSignal } from "solid-js"

// Shortcuts of one character, such as / for search, can be turned off:
// voice control types what it hears, so a word spoken near the microphone
// would set them off one letter at a time.

const key = "chek.keys.single"

function stored(): boolean {
  try {
    return localStorage.getItem(key) !== "off"
  } catch {
    return true
  }
}

const [singleKeys, setSingleKeys] = createSignal(stored())

/** Whether shortcuts of one character work. */
export { singleKeys }

export function useSingleKeys(on: boolean) {
  try {
    localStorage.setItem(key, on ? "on" : "off")
  } catch {
    // Storage can be refused; the choice lasts until reload.
  }
  setSingleKeys(on)
}
