import { For, Match, Show, Switch, createEffect, createSignal } from "solid-js"
import { createResource } from "../lib/resource.ts"
import { AlertCircle, Spinner } from "../components/icons.tsx"
import { Alert } from "../components/ui/alert.tsx"
import { Button } from "../components/ui/button.tsx"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "../components/ui/dialog.tsx"
import { Skeleton } from "../components/ui/skeleton.tsx"
import { cn } from "../lib/cn.ts"
import { adminSession } from "./AdminShell.tsx"
import { type Library, scanFailures } from "./api.ts"
import {
  type LoadedFailures,
  failureLine,
  reasonSentence,
  splitPath,
  withPage,
} from "./scanFailures.ts"
import { call, message } from "./util.ts"

/**
 * A quiet line under a library whose last scan left files out, such as
 * "3 files couldn't be read", which opens the list of them with the
 * server's reason for each. Nothing at all when the scan read everything,
 * or the server is from before scans counted.
 */
export function ScanFailures(props: { library: Library; class?: string }) {
  const session = adminSession()
  const [open, setOpen] = createSignal(false)
  const line = () => failureLine(props.library)

  // Asked for when the list opens, and again once another scan has finished.
  const [first] = createResource(
    () => (open() ? ([props.library.id, props.library.scan.finishedAt] as const) : undefined),
    ([id]) => call(scanFailures(session, id)),
  )
  const [loaded, setLoaded] = createSignal<LoadedFailures>()
  const [more, setMore] = createSignal<{ busy: boolean; error?: string }>({ busy: false })

  createEffect(() => {
    const page = first.error ? undefined : first()
    setLoaded(page && withPage({ items: [] }, page))
    setMore({ busy: false })
  })

  const showMore = async () => {
    const before = loaded()
    if (!before?.nextCursor || more().busy) return
    setMore({ busy: true })
    try {
      const page = await call(scanFailures(session, props.library.id, before.nextCursor))
      // Dropped if the list was closed or loaded afresh while this was asked.
      if (loaded() === before) setLoaded(withPage(before, page, before.nextCursor))
      setMore({ busy: false })
    } catch (failure) {
      setMore({ busy: false, error: message(failure) })
    }
  }

  return (
    <Show when={line()}>
      {(text) => (
        <>
          <button
            type="button"
            class={cn(
              "justify-self-start rounded-sm text-left text-sm text-muted-foreground underline decoration-muted-foreground/40 underline-offset-4 transition-colors hover:text-foreground focus-visible:ring-3 focus-visible:ring-ring/40 focus-visible:outline-none",
              props.class,
            )}
            onClick={() => setOpen(true)}
          >
            {text()}
          </button>
          <Dialog open={open()} onOpenChange={setOpen}>
            <DialogContent>
              <DialogHeader>
                <DialogTitle>{text()}</DialogTitle>
                <DialogDescription>
                  {props.library.kind === "folder"
                    ? `The last scan of ${props.library.name} left these out. Everything else was added. Fix or replace a file, then scan again.`
                    : `The last sync of ${props.library.name} left these out. Everything else was added.`}
                </DialogDescription>
              </DialogHeader>
              <Switch>
                <Match when={first.error}>
                  <Alert variant="destructive">
                    <AlertCircle />
                    <p>{message(first.error)}</p>
                  </Alert>
                </Match>
                <Match when={loaded()?.items.length === 0}>
                  <p class="text-[15px] text-muted-foreground">
                    Nothing to list. Scan again to see what the next scan leaves out.
                  </p>
                </Match>
                <Match when={loaded()}>
                  {(list) => (
                    <div class="grid gap-4">
                      <ul class="divide-y border-y">
                        <For each={list().items}>
                          {(failure) => {
                            const path = splitPath(failure.path)
                            return (
                              <li class="grid gap-0.5 py-3">
                                <span class="text-[15px] font-semibold break-words">
                                  {path.name}
                                </span>
                                <Show when={path.folder}>
                                  <span class="text-sm break-words text-muted-foreground">
                                    {path.folder}
                                  </span>
                                </Show>
                                <span class="text-sm break-words">
                                  {reasonSentence(failure.reason)}
                                </span>
                              </li>
                            )
                          }}
                        </For>
                      </ul>
                      <Show when={more().error}>
                        {(error) => (
                          <Alert variant="destructive">
                            <AlertCircle />
                            <p>{error()}</p>
                          </Alert>
                        )}
                      </Show>
                      <Show when={list().nextCursor}>
                        <Button
                          variant="outline"
                          size="sm"
                          class="justify-self-start"
                          disabled={more().busy}
                          onClick={() => void showMore()}
                        >
                          <Show when={more().busy}>
                            <Spinner />
                          </Show>
                          Show more
                        </Button>
                      </Show>
                    </div>
                  )}
                </Match>
                <Match when={true}>
                  <div aria-busy="true" class="divide-y border-y">
                    <p class="sr-only" role="status">
                      Loading…
                    </p>
                    <For each={[0, 1, 2]}>
                      {() => (
                        <div class="grid gap-2 py-3">
                          <Skeleton class="h-4 w-40" />
                          <Skeleton class="h-4 w-64" />
                        </div>
                      )}
                    </For>
                  </div>
                </Match>
              </Switch>
            </DialogContent>
          </Dialog>
        </>
      )}
    </Show>
  )
}
