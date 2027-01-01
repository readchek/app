import { For, Show, createSignal } from "solid-js"
import { ArrowUpDown } from "../../components/icons.tsx"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuTrigger,
} from "../../components/ui/dropdown-menu.tsx"
import {
  Popover,
  PopoverContent,
  PopoverTitle,
  PopoverTrigger,
} from "../../components/ui/popover.tsx"
import { cn } from "../../lib/cn.ts"
import { type SeriesSort, seriesSorts } from "../client.ts"

const names: Record<SeriesSort, string> = {
  title: "Title",
  added: "Recently added",
  read: "Recently read",
}

const quiet = cn(buttonVariants({ variant: "ghost", size: "sm" }), "text-muted-foreground")

/** What a library's series are sorted by. A phone shows only its icon. */
export function SortMenu(props: { sort: SeriesSort; onSort: (sort: SeriesSort) => void }) {
  return (
    <DropdownMenu placement="bottom-end" modal={false}>
      <DropdownMenuTrigger class={cn(quiet, "h-10")}>
        <ArrowUpDown />
        <span class="max-sm:sr-only">
          <span class="sr-only">Sort by </span>
          {names[props.sort]}
        </span>
      </DropdownMenuTrigger>
      <DropdownMenuContent class="min-w-48">
        <DropdownMenuRadioGroup
          value={props.sort}
          onChange={(sort) => props.onSort(sort as SeriesSort)}
        >
          <For each={seriesSorts}>
            {(sort) => <DropdownMenuRadioItem value={sort}>{names[sort]}</DropdownMenuRadioItem>}
          </For>
        </DropdownMenuRadioGroup>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

/** Starts the list at a letter. The first letter is the whole list. */
export function LetterMenu(props: {
  letters: string[]
  /** The letter the list starts at, when it isn't the first. */
  from: string | undefined
  onFrom: (letter: string | undefined) => void
}) {
  const [open, setOpen] = createSignal(false)
  const choose = (letter: string | undefined) => {
    setOpen(false)
    if (letter !== props.from) props.onFrom(letter)
  }
  return (
    <Popover open={open()} onOpenChange={setOpen} placement="bottom-end">
      <PopoverTrigger class={cn(quiet, "h-10")}>
        <Show
          when={props.from}
          fallback={
            <>
              <span aria-hidden="true">A–Z</span>
              <span class="sr-only">Jump to a letter</span>
            </>
          }
        >
          <span>From {props.from}</span>
          <span class="sr-only">, jump to another letter</span>
        </Show>
      </PopoverTrigger>
      <PopoverContent class="w-72 p-3">
        <PopoverTitle class="sr-only">Jump to a letter</PopoverTitle>
        <div class="grid grid-cols-6 gap-1">
          <For each={props.letters}>
            {(letter, index) => {
              const target = () => (index() === 0 ? undefined : letter)
              const here = () => props.from === target()
              return (
                <Button
                  variant={here() ? "secondary" : "ghost"}
                  class="h-10 px-0 text-[15px]"
                  aria-current={here() ? "true" : undefined}
                  onClick={() => choose(target())}
                >
                  {letter}
                </Button>
              )
            }}
          </For>
        </div>
      </PopoverContent>
    </Popover>
  )
}
