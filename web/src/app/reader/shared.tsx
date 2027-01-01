import { type JSX, Show, createEffect, createSignal, onCleanup, onMount } from "solid-js"
import { useNavigate, useRouter } from "@tanstack/solid-router"
import { ChevronLeft, ChevronRight, Expand, Shrink } from "../../components/icons.tsx"
import { Button } from "../../components/ui/button.tsx"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "../../components/ui/dialog.tsx"
import { announce, focusReturns } from "../../lib/announce.ts"
import { cn } from "../../lib/cn.ts"
import type { Progress } from "../client.ts"
import { canFillScreen, isFullScreen, toggleFullScreen } from "./fullscreen.ts"
import { singleKeys } from "../keys.ts"
import type { createKeeper } from "./keeper.ts"
import { useTitle } from "../title.ts"

// What the comic and book readers share: keeping the reader's place, the
// prompt when another device read on, the bars over the page, and what to
// read next.

export { type Positions, createKeeper } from "./keeper.ts"

/** The chapter or book next to the one open, in its series. */
export type Neighbor = {
  title: string
  /**
   * Opens it in place of the one open. Reading on into it starts at its
   * first page and reading back into it at its last; with neither, it
   * opens where it was left.
   */
  open: (from?: "start" | "end") => void
  /** Fetches what opening it will need, ahead of the turn that opens it. */
  prepare?: () => void
}

/** What's either side of the open chapter or book, for one that's part of a series. */
export type Neighbors = {
  previous?: Neighbor
  next?: Neighbor
  /** Why nothing is next, when nothing is: more is still to come, or the series is over. */
  ending: "caughtUp" | "last"
  /** What the series is made of, for naming the way on. */
  unit: "chapter" | "book"
}

// How the chapter now opening was reached, kept only across the switch
// to it: reading into a chapter starts at one of its ends, and comes
// without the controls, since nobody asked for them.
let arriving: "start" | "end" | undefined
// The path of a reader that another is opening from. Chapters can share a path, so
// their change isn't a new screen for ScreenFocus to speak.
let switchingFrom: string | undefined

/** Notes that the next chapter to open was read into, forward from the last page or back from the first. */
export function arriveBy(from: "start" | "end" | undefined) {
  arriving = from
  switchingFrom = location.pathname
}

/** How the chapter opening now was reached, once. */
export function takeArrival(): "start" | "end" | undefined {
  const from = arriving
  arriving = undefined
  return from
}

// When the wheel last turned, and the time before that, to tell a scroll
// still running from a new one.
let wheelAt = 0
let wheelBefore = 0
window.addEventListener(
  "wheel",
  (event) => {
    wheelBefore = wheelAt
    wheelAt = event.timeStamp
  },
  { capture: true, passive: true },
)

/**
 * Drops what's left of the scroll that opened this chapter. A trackpad
 * keeps sending its glide for a second, which would carry the reader
 * down the new chapter's first pages unread.
 */
export function settleWheel(element: HTMLElement) {
  let settling = true
  element.addEventListener(
    "wheel",
    (event) => {
      if (!settling) return
      if (event.timeStamp - wheelBefore < 180) {
        event.preventDefault()
        event.stopPropagation()
      } else settling = false
    },
    { capture: true, passive: false },
  )
}

/** Asks which place to keep when another device read on. */
export function ConflictDialog(props: {
  keeper: ReturnType<typeof createKeeper>
  /** Where the other device is, such as "page 12". */
  place: (other: Progress) => string
  onTake: (other: Progress) => void
}) {
  return (
    <Dialog
      open={props.keeper.conflict() !== undefined}
      onOpenChange={(open) => {
        if (!open) props.keeper.keepMine()
      }}
    >
      <DialogContent>
        <DialogHeader>
          <DialogTitle>Read on another device</DialogTitle>
          <DialogDescription>
            {props.keeper.conflict()?.device ?? "Another device"} is at{" "}
            {props.keeper.conflict() ? props.place(props.keeper.conflict()!) : "another place"}. Go
            there, or keep reading here?
          </DialogDescription>
        </DialogHeader>
        <DialogFooter>
          <Button variant="outline" onClick={() => props.keeper.keepMine()}>
            Stay here
          </Button>
          <Button
            onClick={() => {
              const other = props.keeper.takeTheirs()
              if (other) props.onTake(other)
            }}
          >
            Go there
          </Button>
        </DialogFooter>
      </DialogContent>
    </Dialog>
  )
}

/** Leaves the reader for where the person came from, or Reading Now when they opened it directly. */
export function useCloseReader(): () => void {
  const navigate = useNavigate()
  const router = useRouter()
  return () => {
    if (router.history.canGoBack()) router.history.back()
    else void navigate({ to: "/" })
  }
}

/** What the reader's keys do beyond turning pages: a book's text size, or a comic's zoom. */
export type ReaderKeys = { close(): void; larger?(): void; smaller?(): void }

/**
 * Escape closes the reader, + and − make the page bigger or smaller, and F
 * fills the screen. The last three are off without single-key shortcuts. Returns the handler for keys the
 * book's page passes on, since its frame keeps
 * them from this document.
 */
export function createReaderKeys(keys: ReaderKeys): (key: string) => boolean {
  const press = (key: string) => {
    const action =
      key === "Escape"
        ? keys.close
        : !singleKeys()
          ? undefined
          : key === "+" || key === "="
            ? keys.larger
            : key === "-" || key === "_"
              ? keys.smaller
              : key.toLowerCase() === "f" && canFillScreen
                ? toggleFullScreen
                : undefined
    action?.()
    return action !== undefined
  }
  const keydown = (event: KeyboardEvent) => {
    const target = event.target instanceof Element ? event.target : null
    if (
      event.defaultPrevented ||
      event.metaKey ||
      event.ctrlKey ||
      event.altKey ||
      // Kobalte closes a dialog or popover on Escape without marking the
      // event, and focus is inside it while it's open.
      target?.closest("input, textarea, select, [contenteditable], [role=dialog], [role=menu]")
    )
      return
    if (press(event.key)) event.preventDefault()
  }
  addEventListener("keydown", keydown)
  onCleanup(() => removeEventListener("keydown", keydown))
  return press
}

// With a mouse, controls show while it moves and hide once it rests;
// long enough to reach a control, short enough not to sit over the page.
const hideDelay = 2500

const mouse = matchMedia("(hover: hover) and (pointer: fine)")

/** The reader's bars and buttons over the page: when they show, and what keeps them up. */
export type Controls = ReturnType<typeof createControls>

/**
 * Shows and hides the controls over the page. With a mouse, as on a
 * website, they follow the pointer: they show when it moves and hide when
 * it rests, unless it's over them or a control is in use. On a touch
 * screen a tap in the middle of the page shows or hides them, as in the
 * iOS app.
 */
export function createControls(options: { hidden?: boolean } = {}) {
  const [hovering, setHovering] = createSignal(mouse.matches)
  const [shown, setShown] = createSignal(!options.hidden)
  const holds = new Set<string>()
  let timer: ReturnType<typeof setTimeout> | undefined

  const schedule = () => {
    clearTimeout(timer)
    if (hovering() && holds.size === 0) timer = setTimeout(() => setShown(false), hideDelay)
  }
  const show = () => {
    setShown(true)
    schedule()
  }
  const followDevice = (event: MediaQueryListEvent) => {
    setHovering(event.matches)
    show()
  }
  mouse.addEventListener("change", followDevice)
  // Tab brings the controls up, and they stay while the keyboard moves the
  // slider. Other keys read on.
  const keydown = (event: KeyboardEvent) => {
    if (event.key === "Tab" || document.activeElement?.closest("[role=slider]")) show()
  }
  addEventListener("keydown", keydown, true)
  onCleanup(() => {
    clearTimeout(timer)
    mouse.removeEventListener("change", followDevice)
    removeEventListener("keydown", keydown, true)
  })
  // They start shown, so the reader sees where they are, then get out of the way.
  schedule()

  const hold = (reason: string, held: boolean) => {
    if (held) holds.add(reason)
    else holds.delete(reason)
    if (held) setShown(true)
    schedule()
  }

  return {
    shown,
    /** Whether a mouse drives the controls rather than taps. */
    hovering,
    show,
    hide() {
      clearTimeout(timer)
      setShown(false)
    },
    /**
     * A page was turned on a touch screen, where the controls don't hide
     * by themselves: reading on puts them away, as in the iOS app, unless
     * one of them is in use.
     */
    read() {
      if (!hovering() && holds.size === 0) setShown(false)
    },
    /** The mouse moved over the page. */
    moved() {
      if (hovering()) show()
    },
    /** A tap in the middle of the page, which shows or hides the controls on a touch screen. */
    tap() {
      if (!hovering()) setShown((now) => !now)
    },
    /** Keeps the controls up while `held`, such as while a menu is open. */
    hold,
    /** Keeps the controls up while the mouse is over `element` or presses it, such as a bar. */
    watch(element: HTMLElement, name: string) {
      element.addEventListener("pointerenter", (event) => {
        if (event.pointerType === "mouse") hold(`${name} pointer`, true)
      })
      element.addEventListener("pointerleave", (event) => {
        if (event.pointerType === "mouse") hold(`${name} pointer`, false)
      })
      // Captured, since the slider's thumb stops its pointer events.
      element.addEventListener(
        "pointerdown",
        () => {
          hold(`${name} press`, true)
          const release = () => {
            hold(`${name} press`, false)
            // The slider focuses its thumb as a drag ends, and would then take
            // the arrow keys, which turn pages everywhere else. Tabbing to it
            // keeps them.
            setTimeout(() => {
              const focused = document.activeElement
              if (focused instanceof HTMLElement && element.contains(focused)) {
                if (focused.closest("[role=slider]")) focused.blur()
              }
            })
          }
          addEventListener("pointerup", release, { once: true, capture: true })
        },
        true,
      )
      // The keyboard on a control keeps them all up, for as long as it
      // takes to find the one that's wanted. A click leaves focus behind
      // too, but the mouse has moved on, so that doesn't count.
      element.addEventListener("focusin", (event) => {
        const returning = focusReturns()
        if (returning && event.target instanceof HTMLElement) {
          // Back from a dialog. A choice made there has put the controls
          // away, and someone using a mouse isn't on the button at all.
          if (!shown()) event.target.blur()
          if (!shown() || returning === "pointer") return
        }
        if (event.target instanceof Element && event.target.matches(":focus-visible")) {
          hold(`${name} focus`, true)
        }
      })
      element.addEventListener("focusout", () => hold(`${name} focus`, false))
    },
  }
}

/**
 * Ties something over the page to the controls: it stays up while used,
 * and lets go of focus once hidden. Hidden, it's only see-through: the
 * keyboard and screen readers still reach it, and reaching it shows it.
 * Returns the ref for its element.
 */
function useControl(controls: Controls, name: string): (element: HTMLElement) => void {
  let element: HTMLElement | undefined
  createEffect(() => {
    if (controls.shown()) return
    // Focus left on a hidden control would take keys from the page.
    const focused = document.activeElement
    if (focused instanceof HTMLElement && element?.contains(focused)) focused.blur()
  })
  return (node) => {
    element = node
    controls.watch(node, name)
  }
}

/** The bar over the top of the page: back, the title, and the reader's buttons. */
export function TopBar(props: {
  controls: Controls
  title: string
  subtitle?: string
  children?: JSX.Element
  class?: string
}) {
  const close = useCloseReader()
  const ref = useControl(props.controls, "top")
  useTitle(() => props.title)
  onMount(() => {
    if (switchingFrom === location.pathname) announce(props.title)
    switchingFrom = undefined
  })
  return (
    <header
      ref={ref}
      class={cn(
        "absolute inset-x-0 top-0 z-10 flex items-center gap-2 border-b bg-background/95 px-2 pt-[calc(0.5rem+env(safe-area-inset-top))] pb-2 transition-[opacity,transform] duration-200 sm:px-4",
        !props.controls.shown() && "pointer-events-none -translate-y-2 opacity-0",
        props.class,
      )}
    >
      <Button
        variant="ghost"
        size="sm"
        class="size-10 px-0 [&_svg]:size-5"
        aria-label="Close"
        aria-keyshortcuts="Escape"
        onClick={close}
      >
        <ChevronLeft />
      </Button>
      <div class="min-w-0 flex-1 text-center">
        <h1 class="truncate font-sans text-[15px] font-semibold">{props.title}</h1>
        <Show when={props.subtitle}>
          <p class="truncate text-[13px] text-muted-foreground">{props.subtitle}</p>
        </Show>
      </div>
      <div class="flex items-center">
        {props.children}
        <Show when={canFillScreen}>
          <Button
            variant="ghost"
            size="sm"
            class="size-10 px-0 [&_svg]:size-5"
            aria-label={isFullScreen() ? "Exit full screen" : "Full screen"}
            aria-keyshortcuts={singleKeys() ? "F" : undefined}
            onClick={toggleFullScreen}
          >
            <Show when={isFullScreen()} fallback={<Expand />}>
              <Shrink />
            </Show>
          </Button>
        </Show>
      </div>
    </header>
  )
}

/** The bar along the bottom of the page. */
export function BottomBar(props: { controls: Controls; children: JSX.Element; class?: string }) {
  const ref = useControl(props.controls, "bottom")
  return (
    <footer
      ref={ref}
      class={cn(
        "absolute inset-x-0 bottom-0 z-10 border-t bg-background/95 px-5 pt-3 pb-[calc(0.75rem+env(safe-area-inset-bottom))] transition-[opacity,transform] duration-200",
        !props.controls.shown() && "pointer-events-none translate-y-2 opacity-0",
        props.class,
      )}
    >
      <div class="mx-auto grid max-w-3xl gap-2.5">{props.children}</div>
    </footer>
  )
}

/**
 * Page turn buttons at either side of the page, for a mouse. They show and
 * hide with the controls. Touch screens turn pages with taps and swipes, so
 * there they show only to the keyboard and to screen readers, whose own
 * gestures take the place of both.
 */
export function PageButtons(props: {
  controls: Controls
  /** Whether forward is toward the left, as in a right-to-left book. */
  rtl: boolean
  previous: () => void
  next: () => void
}) {
  const side = (left: boolean) => {
    const ref = useControl(props.controls, left ? "left" : "right")
    const forward = () => left === props.rtl
    return (
      <Button
        ref={ref}
        variant="outline"
        size="sm"
        class={cn(
          "absolute top-1/2 z-10 size-10 -translate-y-1/2 px-0 transition-opacity duration-200 [&_svg]:size-5",
          left ? "left-2" : "right-2",
          (!props.controls.shown() || !props.controls.hovering()) &&
            "pointer-events-none opacity-0 focus-visible:opacity-100",
        )}
        aria-label={forward() ? "Next page" : "Previous page"}
        onClick={() => (forward() ? props.next() : props.previous())}
      >
        {left ? <ChevronLeft /> : <ChevronRight />}
      </Button>
    )
  }
  return (
    <>
      {side(true)}
      {side(false)}
    </>
  )
}

/**
 * The keys of the slider through the pages, as the ref for its element.
 * Each press turns a page. The slider's own steps are positions, and one of
 * those can stay on the same spread or the same screen of text, which left
 * the slider where it was however often it was pressed. It also held its
 * change back until focus left.
 */
export function sliderKeys(options: {
  /** Whether the slider runs right to left. */
  rtl: () => boolean
  turn: (forward: boolean) => unknown
  goToEnd: (last: boolean) => unknown
}): (element: HTMLElement) => void {
  let turning = false
  const press = async (action: () => unknown) => {
    // A held key waits for each page, so it can't run past the last one.
    if (turning) return
    turning = true
    try {
      await action()
    } finally {
      turning = false
    }
  }
  const keydown = (event: KeyboardEvent) => {
    if (event.metaKey || event.ctrlKey || event.altKey) return
    const actions: Record<string, () => unknown> = {
      ArrowRight: () => options.turn(!options.rtl()),
      ArrowLeft: () => options.turn(options.rtl()),
      ArrowUp: () => options.turn(true),
      ArrowDown: () => options.turn(false),
      PageUp: () => options.turn(true),
      PageDown: () => options.turn(false),
      Home: () => options.goToEnd(false),
      End: () => options.goToEnd(true),
    }
    const action = actions[event.key]
    if (!action) return
    event.preventDefault()
    event.stopPropagation()
    void press(action)
  }
  // Refs can be called twice for one element, and the same listener is
  // only ever added once.
  return (element) => element.addEventListener("keydown", keydown, true)
}

/** Speaks where each page turn lands, which the label in the bottom bar shows. */
export function PageStatus(props: { children: JSX.Element }) {
  return (
    <p class="sr-only" role="status">
      {props.children}
    </p>
  )
}

/**
 * The way to the chapters either side, in the bottom bar's corners: back
 * at the start of the slider and on at its end, the same two places in
 * every book and comic.
 */
export function ChapterButtons(props: {
  neighbors: Neighbors | undefined
  /** Whether the slider runs right to left, which puts the way on at the left. */
  rtl: boolean
  go: (neighbor: Neighbor) => void
  /** Where you are, between the two. */
  children: JSX.Element
}) {
  const button = (which: "previous" | "next") => {
    const neighbor = () => props.neighbors?.[which]
    const atStart = () => (which === "previous") !== props.rtl
    return (
      <Show when={props.neighbors?.previous || props.neighbors?.next} fallback={<span />}>
        <Button
          variant="ghost"
          size="sm"
          class={cn(
            "h-8 gap-0.5 px-1.5 text-[13px] font-semibold [&_svg]:size-4",
            atStart() ? "justify-self-start" : "justify-self-end",
          )}
          disabled={!neighbor()}
          title={neighbor()?.title}
          onClick={() => {
            const found = neighbor()
            if (found) props.go(found)
          }}
        >
          <Show when={atStart()}>
            <ChevronLeft />
          </Show>
          {which === "previous" ? "Previous" : "Next"} {props.neighbors!.unit}
          <Show when={!atStart()}>
            <ChevronRight />
          </Show>
        </Button>
      </Show>
    )
  }
  return (
    <div class="grid grid-cols-[1fr_auto_1fr] items-center gap-2">
      {button(props.rtl ? "next" : "previous")}
      {props.children}
      {button(props.rtl ? "previous" : "next")}
    </div>
  )
}
