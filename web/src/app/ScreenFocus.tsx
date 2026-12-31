import { onCleanup } from "solid-js"
import { useRouter } from "@tanstack/solid-router"
import { announce, announcement } from "../lib/announce.ts"
import { appName } from "./title.ts"

// A browser that loads a page starts the keyboard at its top and has
// screen readers speak its title. Moving between screens without loading
// does neither, so this does both.

/** Every screen's content is in the one `main` with this id. */
export const mainId = "main"

const main = () => document.getElementById(mainId)

/** The screen's first Tab stop, past the navigation to what the screen is about. */
export function SkipLink() {
  return (
    <a
      href={`#${mainId}`}
      class="sr-only z-50 rounded-full bg-primary px-5 py-3 font-semibold text-primary-foreground focus:not-sr-only focus:fixed focus:start-4 focus:top-4"
      onClick={(event) => {
        // The address keeps the screen, not the jump.
        event.preventDefault()
        main()?.focus()
      }}
    >
      Skip to content
    </a>
  )
}

/** Moves focus to each new screen and speaks its title. Drawn once, in the root. */
export function ScreenFocus() {
  const router = useRouter()
  // The link each screen was left by, so going back returns to it.
  const leftBy = new Map<string, string>()
  const key = (location: { state: object; href: string }) =>
    (location.state as { __TSR_key?: string }).__TSR_key ?? location.href
  let goingBack = false
  let waiting: MutationObserver | undefined
  let titled: ReturnType<typeof setTimeout> | undefined
  let titleBefore = document.title

  /**
   * Speaks the screen's title. Screens named after what they show take it
   * once that loads, and until then the last screen's title is still up, so
   * this waits for it to change, for a while.
   */
  const speakTitle = (tries = 20) => {
    clearTimeout(titled)
    titled = setTimeout(() => {
      const waits = document.title === titleBefore || document.title === appName
      if (waits && tries > 0) speakTitle(tries - 1)
      else announce(document.title)
    }, 500)
  }

  const stopWaiting = () => {
    waiting?.disconnect()
    waiting = undefined
  }

  /** Focuses the link this screen was left by, once its list has loaded, unless the person moves on first. */
  const returnTo = (href: string) => {
    const from = document.activeElement
    const find = () => {
      if (document.activeElement !== from) return stopWaiting()
      for (const link of main()?.querySelectorAll("a") ?? []) {
        if (link.getAttribute("href") !== href) continue
        link.focus({ preventScroll: true })
        return stopWaiting()
      }
    }
    waiting = new MutationObserver(find)
    waiting.observe(document.body, { childList: true, subtree: true })
    setTimeout(stopWaiting, 5000)
    find()
  }

  const subscriptions = [
    router.history.subscribe(({ action }) => {
      goingBack = action.type === "BACK" || action.type === "GO"
    }),
    router.subscribe("onBeforeNavigate", ({ fromLocation, pathChanged }) => {
      if (pathChanged) titleBefore = document.title
      const link = document.activeElement?.closest("a")
      if (!fromLocation || !pathChanged || !link || !main()?.contains(link)) return
      leftBy.set(key(fromLocation), link.getAttribute("href") ?? "")
    }),
    router.subscribe("onRendered", ({ fromLocation, toLocation, pathChanged }) => {
      if (!fromLocation || !pathChanged) return
      stopWaiting()
      // A dialog that closed as the screen changed hands focus back to its
      // button first; the screen comes after.
      setTimeout(() => {
        const screen = main()
        if (!screen || screen.contains(document.activeElement)) return
        screen.focus({ preventScroll: true })
        const href = goingBack ? leftBy.get(key(toLocation)) : undefined
        if (href) returnTo(href)
      })
      speakTitle()
    }),
  ]
  onCleanup(() => {
    for (const end of subscriptions) end()
    stopWaiting()
    clearTimeout(titled)
  })

  return (
    <p class="sr-only" role="status">
      {announcement()}
    </p>
  )
}
