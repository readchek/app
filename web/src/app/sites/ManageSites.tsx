import { For, Match, Show, Switch, createMemo, createSignal } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { Link, useParams } from "@tanstack/solid-router"
import { Failure } from "../../components/Notice.tsx"
import { Spinner } from "../../components/icons.tsx"
import { Badge } from "../../components/ui/badge.tsx"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import { Skeleton } from "../../components/ui/skeleton.tsx"
import { announce, refocus } from "../../lib/announce.ts"
import { type Account, host } from "../accounts.ts"
import { Breadcrumbs, Screen } from "../AppShell.tsx"
import { accountProblem, routeAccount } from "../shared/data.ts"
import {
  type ContentFormat,
  availableExtensions,
  installExtension,
  installedExtensions,
  uninstallExtension,
} from "./api.ts"
import { siteHost } from "./titles.ts"

/** One row: a site offered by a repository, the one you added, or both. */
type Row = {
  id: string
  name: string
  sites: string[]
  formats: ContentFormat[]
  repositoryId: number
  version: string
  installed: string | null
  /** The server lost the site's file and couldn't download it again. */
  fileMissing: boolean
  /** False when the server is too old to run any version the repository lists. */
  supported: boolean
  /** Why the site can't be added or updated until the server is, if that's so. */
  needsServer: string | null
}

const rowId = (row: Row) => `site-${row.repositoryId}-${row.id}`

const needsChek = (release: string | undefined) =>
  release ? `needs Chek ${release} or newer` : "needs a newer Chek"

const formatNames: Record<ContentFormat, string> = {
  images: "Comics",
  epub: "Books",
  pdf: "PDFs",
}

/** The sites your server's repositories offer, to add, update or remove. */
export function ManageSites() {
  const params = useParams({ from: "/app/sites/$server/manage" })
  const account = createMemo(() => {
    try {
      return routeAccount(params().server)
    } catch {
      return undefined
    }
  })

  return (
    <Screen
      title="Add or remove sites"
      lead={account() && `The sites ${host(account()!.server)} can read from.`}
      back={<Breadcrumbs trail={[{ label: "Sites", to: { to: "/sites" } }]} />}
      narrow
    >
      <Show when={account()} fallback={<Failure error={accountProblem(params().server)} />}>
        {(current) => <SiteList account={current()} />}
      </Show>
    </Screen>
  )
}

function SiteList(props: { account: Account }) {
  const [rows, { refetch }] = createResource(
    () => props.account,
    async (account): Promise<Row[]> => {
      const [available, installed] = await Promise.all([
        availableExtensions(account),
        installedExtensions(account),
      ])
      const listed: Row[] = available.map((item) => {
        const own = installed.find(
          (own) => own.id === item.id && own.repositoryId === item.repositoryId,
        )
        return {
          id: item.id,
          name: item.name,
          sites: item.sites,
          formats: item.formats,
          repositoryId: item.repositoryId,
          version: item.version,
          installed: own?.version ?? null,
          fileMissing: own?.fileMissing === true,
          supported: item.supported !== false,
          needsServer: own?.blockedUpdate
            ? `Version ${own.blockedUpdate.version} ${needsChek(own.blockedUpdate.minServer)}.`
            : item.supported === false
              ? `${own ? "Newer versions" : "This site"} ${needsChek(item.minServer)}.`
              : null,
        }
      })
      // Sites added from a repository that's gone stay removable.
      const orphans = installed
        .filter((own) => !listed.some((row) => row.id === own.id && row.installed))
        .map((own) => ({
          ...own,
          installed: own.version,
          fileMissing: own.fileMissing === true,
          supported: true,
          needsServer: null,
        }))
      return [...listed, ...orphans].sort((a, b) => a.name.localeCompare(b.name))
    },
  )
  const [working, setWorking] = createSignal<string>()
  const [error, setError] = createSignal<unknown>()

  const act = async (row: Row, done: string, action: () => Promise<unknown>) => {
    setWorking(`${row.repositoryId}/${row.id}`)
    setError(undefined)
    try {
      await action()
      await refetch()
      announce(`${row.name} ${done}.`)
    } catch (failure) {
      setError(failure)
    } finally {
      setWorking(undefined)
      // The button pressed gave way to another, which takes its place.
      refocus(() =>
        document.getElementById(rowId(row))?.querySelector<HTMLElement>("button:not(:disabled)"),
      )
    }
  }

  return (
    <>
      <Show when={error()}>
        <div class="mb-6">
          <Failure error={error()} />
        </div>
      </Show>
      <Switch>
        <Match when={rows.error}>
          <Failure error={rows.error} retry={() => void refetch()} />
        </Match>
        <Match when={rows()}>
          {(list) => (
            <Show
              when={list().length > 0}
              fallback={
                <p class="text-[15px] text-muted-foreground">
                  <Show
                    when={props.account.user.role === "admin"}
                    fallback="No sites to add yet. Your server's admin adds the repositories they come from."
                  >
                    No sites to add yet. Sites come from extension repositories.{" "}
                    <Link
                      to="/admin/extensions"
                      search={{ server: props.account.server }}
                      class={buttonVariants({ variant: "link", size: "inline" })}
                    >
                      Check your repositories
                    </Link>{" "}
                    in the admin panel, and their sites show up here.
                  </Show>
                </p>
              }
            >
              <ul class="divide-y border-y">
                <For each={list()}>
                  {(row) => {
                    const busy = () => working() === `${row.repositoryId}/${row.id}`
                    const update = () =>
                      row.supported && row.installed !== null && row.installed !== row.version
                    return (
                      <li id={rowId(row)} class="flex items-center gap-4 py-4">
                        <div class="min-w-0 flex-1">
                          <p class="flex items-center gap-2 text-[17px]">
                            <span class="truncate">{row.name}</span>
                            <Show when={row.installed}>
                              <Badge variant="success">Added</Badge>
                            </Show>
                          </p>
                          <p class="truncate text-[13px] text-muted-foreground">
                            {[
                              row.sites.map(siteHost).join(", "),
                              row.formats.map((format) => formatNames[format]).join(", "),
                              `Version ${row.installed ?? row.version}`,
                            ].join(" · ")}
                          </p>
                          <Show when={row.fileMissing}>
                            <p class="text-[13px] text-destructive">
                              Your server lost this site's file and couldn't download it again.
                            </p>
                          </Show>
                          <Show when={row.needsServer}>
                            {(notice) => (
                              <p class="text-[13px] text-muted-foreground">{notice()}</p>
                            )}
                          </Show>
                        </div>
                        <div class="flex shrink-0 gap-2">
                          <Show when={busy()}>
                            <Spinner class="size-4 self-center text-link" />
                          </Show>
                          <Switch>
                            <Match when={!row.installed && !row.supported}>
                              <Button size="sm" disabled>
                                Add<span class="sr-only"> {row.name}</span>
                              </Button>
                            </Match>
                            <Match when={!row.installed}>
                              <Button
                                size="sm"
                                disabled={working() !== undefined}
                                onClick={() =>
                                  void act(row, row.installed ? "updated" : "added", () =>
                                    installExtension(props.account, row.id, row.repositoryId),
                                  )
                                }
                              >
                                Add<span class="sr-only"> {row.name}</span>
                              </Button>
                            </Match>
                            <Match when={true}>
                              <Show when={row.fileMissing && row.supported && !update()}>
                                <Button
                                  size="sm"
                                  disabled={working() !== undefined}
                                  onClick={() =>
                                    void act(row, "added again", () =>
                                      installExtension(props.account, row.id, row.repositoryId),
                                    )
                                  }
                                >
                                  Try again<span class="sr-only">, {row.name}</span>
                                </Button>
                              </Show>
                              <Show when={update()}>
                                <Button
                                  size="sm"
                                  disabled={working() !== undefined}
                                  onClick={() =>
                                    void act(row, row.installed ? "updated" : "added", () =>
                                      installExtension(props.account, row.id, row.repositoryId),
                                    )
                                  }
                                >
                                  Update to {row.version}
                                  <span class="sr-only">, {row.name}</span>
                                </Button>
                              </Show>
                              <Button
                                size="sm"
                                variant="outline"
                                disabled={working() !== undefined}
                                onClick={() =>
                                  void act(row, "removed", () =>
                                    uninstallExtension(props.account, row.id),
                                  )
                                }
                              >
                                Remove<span class="sr-only"> {row.name}</span>
                              </Button>
                            </Match>
                          </Switch>
                        </div>
                      </li>
                    )
                  }}
                </For>
              </ul>
            </Show>
          )}
        </Match>
        <Match when={true}>
          <div class="divide-y border-y" aria-hidden="true">
            <For each={[0, 1, 2]}>
              {() => (
                <div class="grid gap-2 py-4">
                  <Skeleton class="h-4 w-44" />
                  <Skeleton class="h-3 w-64" />
                </div>
              )}
            </For>
          </div>
        </Match>
      </Switch>
    </>
  )
}
