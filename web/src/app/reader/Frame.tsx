import { type JSX, Show, createMemo, createSignal } from "solid-js"
import { Portal } from "solid-js/web"
import type { Locator } from "@readchek/reader"
import { ListBullet, Sliders } from "../../components/icons.tsx"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import {
  Popover,
  PopoverContent,
  PopoverTitle,
  PopoverTrigger,
} from "../../components/ui/popover.tsx"
import {
  Slider,
  SliderFill,
  SliderLabel,
  SliderThumb,
  SliderTrack,
} from "../../components/ui/slider.tsx"
import { cn } from "../../lib/cn.ts"
import type { Account } from "../accounts.ts"
import type { Rights } from "../sites/api.ts"
import { createAwake } from "./awake.ts"
import { ChapterEndPage, ChapterStartPage } from "./ChapterEnd.tsx"
import {
  type CommentSource,
  CommentSettings,
  CommentsButton,
  CommentsLink,
  CommentsPanel,
  PANEL_WIDTH,
  createComments,
  isDocked,
} from "./Comments.tsx"
import { ReadingHint } from "./ReadingHint.tsx"
import {
  BottomBar,
  ChapterButtons,
  type Neighbor,
  type Neighbors,
  PageButtons,
  PageStatus,
  type Positions,
  TopBar,
  arriveBy,
  createControls,
  createKeeper,
  settleWheel,
  takeArrival,
} from "./shared.tsx"

/** What a book and a comic both bring to the reader: where to start, and where to keep their place. */
export type Reading = {
  account: Account
  title: string
  subtitle?: string
  start: Locator | null
  positions: Positions
  /** What's either side of it, when it's one of a series. */
  neighbors?: Neighbors
  /** Where readers' comments on it come from, for a chapter from a site that has them. */
  comments?: CommentSource
  /** The terms it came with, for something a site shares openly. */
  rights?: Rights | null
}

export const isFinished = (locator: Locator | null | undefined) =>
  (locator?.locations?.totalProgression ?? 0) >= 1

/** What reading anything needs besides its pages, for a `ReaderFrame` to draw. */
export function createReading(reading: Reading) {
  const { neighbors } = reading
  // Read into from the chapter before or after, or opened from a list.
  const arrival = takeArrival()
  // Reading into a chapter comes without the controls: nobody asked for them.
  const controls = createControls({ hidden: arrival !== undefined })
  const [leaving, setLeaving] = createSignal<"before" | "after">()
  const [contents, setContents] = createSignal(false)

  // The pages either side: one element each, placed by the view in the
  // flow of the pages and drawn by the frame.
  const ends = {
    before: neighbors?.previous ? document.createElement("div") : undefined,
    after: neighbors ? document.createElement("div") : undefined,
  }
  for (const end of [ends.before, ends.after]) end?.style.setProperty("height", "100%")

  /** Opens what's either side, saying how it was reached. */
  const go = (neighbor: Neighbor, from?: "start" | "end") => {
    if (leaving()) return
    setLeaving(neighbor === neighbors?.previous ? "before" : "after")
    arriveBy(from)
    neighbor.open(from)
  }

  return {
    ...reading,
    arrival,
    controls,
    comments: reading.comments && createComments(reading.comments),
    commentSource: reading.comments,
    keeper: createKeeper(reading.positions),
    /** Keeps the screen on a while longer, as something was read. */
    stir: createAwake(),
    ends,
    leaving,
    go,
    /** The view's reader turned past the first or last page. */
    leave(toward: "before" | "after") {
      if (toward === "after") {
        if (neighbors?.next) go(neighbors.next, "start")
      } else if (neighbors?.previous) go(neighbors.previous, "end")
    },
    contents,
    showContents(open: boolean) {
      setContents(open)
      controls.hold("contents", open)
    },
  }
}

/** The reader around its pages: the bars, the settings, the comments and what's either side. */
export function ReaderFrame(props: {
  reading: ReturnType<typeof createReading>
  /** What the pages are, and the element the view draws them in. */
  label: string
  ref: (element: HTMLDivElement) => void
  background?: string
  /** Whether the pages are turned, or scrolled as one strip. */
  motion: "turn" | "scroll"
  rtl: boolean
  previous: () => void
  next: () => void
  /** Under the title, when it's more than the reading's own. */
  subtitle?: string
  /** Where you are, spoken after each turn. */
  status: string | false
  /** The name of the button for the contents, when there are any. */
  contents: string | false
  settings: JSX.Element
  slider: {
    ref: (element: HTMLElement) => void
    label: string
    min: number
    max: number
    value: number
    /** What the value means, for a screen reader. */
    text: string
    disabled: boolean
    onDrag: (value: number) => void
    onDrop: (value: number) => void
  }
  /** Where you are, under the slider. */
  caption: JSX.Element
  children: JSX.Element
}) {
  const { reading } = props
  const { controls, comments, neighbors, ends, leaving, go } = reading
  const slider = createMemo(() => props.slider)
  return (
    <div
      ref={(node) => reading.arrival && settleWheel(node)}
      class="relative h-full transition-[margin] duration-200"
      // The page makes room for the comments beside it rather than going under them.
      style={{
        background: props.background,
        "margin-right": isDocked(comments) ? `${PANEL_WIDTH}px` : "0",
      }}
      onPointerMove={(event) => {
        if (event.pointerType === "mouse" && (event.movementX || event.movementY)) controls.moved()
      }}
    >
      <div ref={props.ref} class="absolute inset-0" role="group" aria-label={props.label} />
      <PageStatus>{props.status}</PageStatus>

      <TopBar
        controls={controls}
        title={reading.title}
        subtitle={props.subtitle ?? reading.subtitle}
      >
        <Show when={comments}>{(shown) => <CommentsButton comments={shown()} />}</Show>
        <Show when={props.contents}>
          {(label) => (
            <Button
              variant="ghost"
              size="sm"
              class="size-10 px-0 [&_svg]:size-5"
              aria-label={label()}
              onClick={() => reading.showContents(true)}
            >
              <ListBullet />
            </Button>
          )}
        </Show>
        <Popover
          placement="bottom-end"
          gutter={8}
          onOpenChange={(open) => controls.hold("settings", open)}
        >
          <PopoverTrigger
            class={cn(
              buttonVariants({ variant: "ghost", size: "sm" }),
              "size-10 px-0 [&_svg]:size-5",
            )}
            aria-label="Reading settings"
          >
            <Sliders />
          </PopoverTrigger>
          <PopoverContent class="grid gap-5">
            <PopoverTitle>Reading settings</PopoverTitle>
            {props.settings}
            <Show when={reading.commentSource}>
              {(source) => <CommentSettings source={source()} />}
            </Show>
          </PopoverContent>
        </Popover>
      </TopBar>

      <Show when={neighbors && ends.after}>
        <Portal mount={ends.after} ref={(node) => (node.style.height = "100%")}>
          <ChapterEndPage
            finished={reading.title}
            neighbors={neighbors!}
            motion={props.motion}
            opening={leaving() === "after"}
            go={(neighbor) => go(neighbor, "start")}
          >
            <Show when={comments}>{(shown) => <CommentsLink comments={shown()} />}</Show>
          </ChapterEndPage>
        </Portal>
      </Show>
      <Show when={ends.before && neighbors?.previous}>
        {(previous) => (
          <Portal mount={ends.before} ref={(node) => (node.style.height = "100%")}>
            <ChapterStartPage
              previous={previous()}
              motion={props.motion}
              opening={leaving() === "before"}
              go={(neighbor) => go(neighbor, "end")}
            />
          </Portal>
        )}
      </Show>
      <Show when={comments}>{(shown) => <CommentsPanel comments={shown()} />}</Show>

      <Show when={props.motion === "turn"}>
        <PageButtons
          controls={controls}
          rtl={props.rtl}
          previous={props.previous}
          next={props.next}
        />
      </Show>

      <BottomBar controls={controls}>
        <Slider
          class="flex-row"
          ref={slider().ref}
          value={[slider().value]}
          minValue={slider().min}
          maxValue={slider().max}
          inverted={props.rtl}
          onChange={(values) => slider().onDrag(values[0]!)}
          onChangeEnd={(values) => slider().onDrop(values[0]!)}
          disabled={slider().disabled}
        >
          <SliderLabel class="sr-only">{slider().label}</SliderLabel>
          <SliderTrack>
            <SliderFill />
            <SliderThumb aria-valuetext={slider().text} />
          </SliderTrack>
        </Slider>
        <ChapterButtons neighbors={neighbors} rtl={props.rtl} go={(neighbor) => go(neighbor)}>
          {props.caption}
        </ChapterButtons>
      </BottomBar>

      <ReadingHint controls={controls} scrolled={props.motion === "scroll"} />
      {props.children}
    </div>
  )
}
