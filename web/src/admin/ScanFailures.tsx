import { For, Match, Show, Switch, createEffect, createMemo, createSignal } from "solid-js"
import { BusyButton } from "../components/BusyButton.tsx"
import { Failure } from "../components/Notice.tsx"
import { createResource } from "../lib/resource.ts"
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from "../components/ui/dialog.tsx"
import { cn } from "../lib/cn.ts"
import { message } from "../lib/message.ts"
import { adminSession } from "./AdminShell.tsx"
import { type Library, scanFailures } from "./api.ts"
import { LoadingRows } from "./parts.tsx"
import {
  type LoadedFailures,
  failureLine,
  reasonSentence,
  splitPath,
  withPage,
} from "./scanFailures.ts"
import { call } from "./util.ts"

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
  // A string, so asking after a scan's progress, which brings the same
  // library as a new object, doesn't load the list afresh.
  const wanted = createMemo(() =>
    open() ? `${props.library.id} ${props.library.scan.finishedAt ?? ""}` : undefined,
  )
  const [first, { refetch }] = createResource(wanted, () =>
    call(scanFailures(session, props.library.id)),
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
              // Tall enough to press, and the focus outline every control shares.
              "justify-self-start rounded-sm py-0.5 text-left text-sm text-muted-foreground underline decoration-muted-foreground/40 underline-offset-4 transition-colors hover:text-foreground",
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
                  <Failure error={first.error} retry={() => void refetch()} />
                </Match>
                <Match when={loaded()?.items.length === 0}>
                  <p class="text-[15px] text-muted-foreground">
                    Nothing to list. Scan again to see what the next scan leaves out.
                  </p>
                </Match>
                <Match when={loaded()}>
                  {(list) => (
                    <div class="grid min-w-0 gap-4">
                      <ul class="min-w-0 divide-y border-y">
                        <For each={list().items}>
                          {(failure) => {
                            const path = splitPath(failure.path)
                            return (
                              // A path can be one long run with nowhere to break, which
                              // would otherwise push the list wider than the dialog.
                              <li class="grid min-w-0 gap-0.5 py-3 [overflow-wrap:anywhere]">
                                <span class="text-[15px] font-semibold">{path.name}</span>
                                <Show when={path.folder}>
                                  <span class="text-sm text-muted-foreground">{path.folder}</span>
                                </Show>
                                <span class="text-sm">{reasonSentence(failure.reason)}</span>
                              </li>
                            )
                          }}
                        </For>
                      </ul>
                      <Show when={more().error}>{(error) => <Failure error={error()} />}</Show>
                      <Show when={list().nextCursor}>
                        <BusyButton
                          variant="outline"
                          size="sm"
                          class="justify-self-start"
                          onClick={() => void showMore()}
                          busy={more().busy}
                        >
                          Show more
                        </BusyButton>
                      </Show>
                    </div>
                  )}
                </Match>
                <Match when={true}>
                  <LoadingRows widths={["w-40", "w-64"]} class="py-3" />
                </Match>
              </Switch>
            </DialogContent>
          </Dialog>
        </>
      )}
    </Show>
  )
}
