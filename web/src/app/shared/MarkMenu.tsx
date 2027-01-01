import { Show } from "solid-js"
import { Ellipsis } from "../../components/icons.tsx"
import { buttonVariants } from "../../components/ui/button.tsx"
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "../../components/ui/dropdown-menu.tsx"
import { cn } from "../../lib/cn.ts"
import type { Mark } from "./marks.ts"

/** What can be said of a book or a series without opening it. */
export function MarkMenu(props: {
  title: string
  /** Whether there's something left to finish. */
  canFinish: boolean
  /** Whether there's a place to forget. */
  canUnread: boolean
  onMark: (mark: Mark) => void
  disabled?: boolean
  class?: string
  /** Whether it covers every book in a series. */
  all?: boolean
  /** Saves the book's file, when it has one to save. */
  onDownload?: () => void
}) {
  const verb = () => (props.all ? "Mark all as" : "Mark as")
  // Not modal, which would hide the page behind it from a screen reader.
  return (
    <DropdownMenu placement="bottom-end" modal={false}>
      <DropdownMenuTrigger
        disabled={props.disabled}
        class={cn(
          buttonVariants({ variant: "ghost", size: "sm" }),
          "size-10 shrink-0 px-0 text-muted-foreground [&_svg]:size-5",
          props.class,
        )}
      >
        <Ellipsis />
        <span class="sr-only">More for {props.title}</span>
      </DropdownMenuTrigger>
      <DropdownMenuContent>
        <Show when={props.canFinish}>
          <DropdownMenuItem onSelect={() => props.onMark("finished")}>
            {verb()} finished
          </DropdownMenuItem>
        </Show>
        <Show when={props.canUnread}>
          <DropdownMenuItem onSelect={() => props.onMark("unread")}>
            {verb()} unread
          </DropdownMenuItem>
        </Show>
        <Show when={props.onDownload}>
          {(download) => (
            <DropdownMenuItem onSelect={() => download()()}>Download file</DropdownMenuItem>
          )}
        </Show>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
