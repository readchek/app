import { For, Match, Switch, createEffect, createMemo, onCleanup } from "solid-js"
import { createResource } from "../lib/resource.ts"
import { Link } from "@tanstack/solid-router"
import { Failure } from "../components/Notice.tsx"
import { ChevronRight, Spinner } from "../components/icons.tsx"
import { Badge } from "../components/ui/badge.tsx"
import { buttonVariants } from "../components/ui/button.tsx"
import { Heading, adminSession } from "./AdminShell.tsx"
import { ScanFailures } from "./ScanFailures.tsx"
import { type Library, libraries } from "./api.ts"
import { LoadingRows } from "./parts.tsx"
import { ago, call } from "./util.ts"

/** Scans report only when asked, so lists ask again this often while one runs. */
export const SCAN_POLL_MS = 2000

/** Where a library reads from, in a few words. */
export function origin(library: Library): string {
  if (library.kind === "folder") return library.path ?? "Folder"
  const source = library.source
  if (!source) return "Source"
  const host = source.url ? new URL(source.url).host : undefined
  switch (source.type) {
    case "komga":
      return `Komga at ${host}`
    case "kavita":
      return `Kavita at ${host}`
    case "extension":
      return `Series followed through ${source.extensionId}`
  }
}

/** A library's last scan, as a badge and a line, or the scan going on now. */
export function ScanStatus(props: { library: Library }) {
  return (
    <Switch>
      <Match when={props.library.scan.status === "scanning"}>
        <Badge variant="secondary" class="gap-1.5">
          <Spinner class="size-3" />
          Scanning
        </Badge>
      </Match>
      <Match when={props.library.scan.status === "failed"}>
        <Badge variant="destructive">Scan failed</Badge>
      </Match>
      <Match when={props.library.scan.finishedAt}>
        {(finished) => <span class="text-sm text-muted-foreground">Scanned {ago(finished())}</span>}
      </Match>
    </Switch>
  )
}

export function Libraries() {
  const session = adminSession()
  const [list, { refetch }] = createResource(() => call(libraries(session)))

  createEffect(() => {
    // The last list that loaded, so one failed check doesn't end the checking.
    if (!list.latest?.some((l) => l.scan.status === "scanning")) return
    const timer = setInterval(() => void refetch(), SCAN_POLL_MS)
    onCleanup(() => clearInterval(timer))
  })

  return (
    <>
      <Heading title="Libraries" lead="Folders and servers that Chek reads books and comics from.">
        <Link to="/admin/libraries/new" search={{}} class={buttonVariants({ size: "sm" })}>
          Add library
        </Link>
      </Heading>
      <Switch>
        <Match when={list.error}>
          <Failure error={list.error} retry={() => void refetch()} />
        </Match>
        <Match when={list()?.length === 0}>
          <div class="grid justify-items-start gap-4 border-y py-8">
            <p class="text-[15px] leading-relaxed text-muted-foreground">
              No libraries yet. Add a folder on this server, or a Komga or Kavita server, and Chek
              scans it for books and comics.
            </p>
            <Link to="/admin/libraries/new" search={{}} class={buttonVariants()}>
              Add your first library
            </Link>
          </div>
        </Match>
        <Match when={list()}>
          {(items) => (
            <ul class="divide-y border-y">
              {/* By id, so a row and a list open on it stay put when a scan's progress is asked for again. */}
              <For each={items().map((library) => library.id)}>
                {(id) => {
                  const library = createMemo<Library>(
                    (before) => items().find((item) => item.id === id) ?? before,
                    items().find((item) => item.id === id)!,
                  )
                  return (
                    <li>
                      <Link
                        to="/admin/libraries/$libraryId"
                        params={{ libraryId: String(library().id) }}
                        class="-mx-3 flex items-center gap-4 rounded-xl px-3 py-4 transition-colors hover:bg-muted/60"
                      >
                        <span class="grid min-w-0 flex-1 gap-0.5">
                          <span class="truncate font-semibold">{library().name}</span>
                          <span class="truncate text-[15px] text-muted-foreground">
                            {origin(library())}
                          </span>
                          <span class="sm:hidden">
                            <ScanStatus library={library()} />
                          </span>
                        </span>
                        <span class="hidden sm:block">
                          <ScanStatus library={library()} />
                        </span>
                        <ChevronRight />
                      </Link>
                      {/* Beside the row's link, not in it: a link can't hold a button. */}
                      <ScanFailures library={library()} class="-mt-2 mb-4 block" />
                    </li>
                  )
                }}
              </For>
            </ul>
          )}
        </Match>
        <Match when={true}>
          <LoadingRows widths={["w-32", "w-56"]} />
        </Match>
      </Switch>
    </>
  )
}
