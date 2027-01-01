import { For, type JSX, Show } from "solid-js"
import { BusyButton } from "../components/BusyButton.tsx"
import { StatusNotice } from "../components/Notice.tsx"
import { Button } from "../components/ui/button.tsx"
import {
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "../components/ui/dialog.tsx"
import { Skeleton } from "../components/ui/skeleton.tsx"
import { cn } from "../lib/cn.ts"
import type { Status } from "../lib/task.ts"

// What more than one admin screen is made of.

/** A titled part of a screen, set apart by a rule like the settings page's lists. */
export function Section(props: { title: string; children: JSX.Element }) {
  return (
    <section class="grid gap-3">
      <h2 class="text-[22px] leading-tight tracking-[-0.03em]">{props.title}</h2>
      {props.children}
    </section>
  )
}

/** A list while it loads: for each row, two lines of the widths given. */
export function LoadingRows(props: {
  rows?: number
  widths: [string, string]
  /** The row's padding, when it isn't a screen's usual. */
  class?: string
}) {
  return (
    <div aria-busy="true" class="divide-y border-y">
      <p class="sr-only" role="status">
        Loading…
      </p>
      <For each={Array.from({ length: props.rows ?? 3 })}>
        {() => (
          <div class={cn("grid gap-2 py-4", props.class)}>
            <Skeleton class={cn("h-4", props.widths[0])} />
            <Skeleton class={cn("h-4", props.widths[1])} />
          </div>
        )}
      </For>
    </div>
  )
}

/** What a dialog asks before something goes for good, with the button that does it. */
export function ConfirmRemoval(props: {
  title: string
  detail: string
  /** What the button says. */
  action: string
  busy: boolean
  disabled: boolean
  status: Status | undefined
  onConfirm: () => void
  onCancel: () => void
}) {
  return (
    <>
      <DialogHeader>
        <DialogTitle>{props.title}</DialogTitle>
        <DialogDescription>{props.detail}</DialogDescription>
      </DialogHeader>
      <Show when={!props.status?.ok}>
        <StatusNotice status={props.status} />
      </Show>
      <DialogFooter>
        <Button variant="outline" onClick={props.onCancel}>
          Cancel
        </Button>
        <BusyButton
          variant="destructive"
          busy={props.busy}
          disabled={props.disabled}
          onClick={props.onConfirm}
        >
          {props.action}
        </BusyButton>
      </DialogFooter>
    </>
  )
}
