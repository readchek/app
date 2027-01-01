import { onCleanup, onMount } from "solid-js"
import { Failure } from "../components/Notice.tsx"
import { Button, buttonVariants } from "../components/ui/button.tsx"
import { mainId } from "./ScreenFocus.tsx"
import { useTitle } from "./title.ts"

/**
 * What shows in place of a screen that couldn't be drawn: most often its
 * code, which loads when it's first opened, was asked for without a
 * connection. Loading the page again is what gets that code, so that's what
 * trying again does, by itself once the connection is back.
 */
export function ScreenError(props: { error: unknown }) {
  useTitle(() => "Couldn't open this")
  const offline = !navigator.onLine
  const reload = () => location.reload()
  onMount(() => {
    console.error(props.error)
    if (offline) addEventListener("online", reload)
  })
  onCleanup(() => removeEventListener("online", reload))
  return (
    <main
      id={mainId}
      tabindex={-1}
      class="mx-auto flex min-h-[70dvh] max-w-md flex-col items-start justify-center gap-6 px-6 outline-none"
    >
      <h1 class="sr-only">Couldn't open this</h1>
      <Failure
        error={
          offline
            ? "You're offline. This opens once you're connected again."
            : "This couldn't be opened. Check your connection and try again."
        }
      />
      <div class="flex flex-wrap gap-3">
        <Button onClick={reload}>Try again</Button>
        {/* A plain link, so the page starts over rather than keeping what went wrong. */}
        <a href="/" class={buttonVariants({ variant: "outline" })}>
          Back to Reading Now
        </a>
      </div>
    </main>
  )
}
