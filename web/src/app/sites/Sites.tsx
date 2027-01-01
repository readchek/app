import { For, Match, Show, Switch, createSignal } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { Link } from "@tanstack/solid-router"
import { Failure } from "../../components/Notice.tsx"
import { ChevronRight, Globe } from "../../components/icons.tsx"
import { Badge, badgeVariants } from "../../components/ui/badge.tsx"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import { Skeleton } from "../../components/ui/skeleton.tsx"
import { type Account, accountKey, accounts, host } from "../accounts.ts"
import { Screen, row } from "../AppShell.tsx"
import { cn } from "../../lib/cn.ts"
import { coverPath, recentlyAdded } from "../client.ts"
import { Cover } from "../Cover.tsx"
import { Shelf, ShelfItem, ShelfPlaceholder } from "../Shelf.tsx"
import { readableLibraries } from "../shared/data.ts"
import { publicationTitle, seriesTitle } from "../titles.ts"
import { SignedOutServers } from "../SignedOut.tsx"
import { type InstalledExtension, installExtension, installedExtensions } from "./api.ts"
import { siteHost } from "./titles.ts"

/** Sites: the extensions you've added on each server, and the new chapters of series it follows. */
export function Sites() {
  const signedIn = () => accounts().filter((a) => !a.expired)
  return (
    <Screen title="Sites" lead="Read from the websites your Chek servers can reach.">
      <SignedOutServers />
      <For each={signedIn()}>
        {(account) => <ServerSites account={account} showHost={signedIn().length > 1} />}
      </For>
    </Screen>
  )
}

function ServerSites(props: { account: Account; showHost: boolean }) {
  const [list, { refetch }] = createResource(
    () => props.account,
    (account) => installedExtensions(account),
  )
  // Updating happens here, where the badge says one is waiting, rather
  // than only from the screen for adding and removing sites.
  const [updating, setUpdating] = createSignal<string>()
  const [updateError, setUpdateError] = createSignal<unknown>()
  const waiting = () =>
    (list.error ? [] : (list() ?? [])).filter((extension) => extension.usable && extension.update)
  const update = async (extensions: InstalledExtension[]) => {
    setUpdateError(undefined)
    for (const extension of extensions) {
      setUpdating(extension.id)
      try {
        await installExtension(props.account, extension.id, extension.repositoryId)
      } catch (failure) {
        // One that fails doesn't stop the others.
        setUpdateError(failure)
      }
    }
    await refetch()
    setUpdating(undefined)
  }
  // Series followed from a site land in a library that runs on its
  // extension; their newest chapters show here, as on iOS's Updates.
  const [followed] = createResource(
    () => props.account,
    async (account) =>
      (await readableLibraries(account)).filter((library) => library.source?.type === "extension"),
  )

  return (
    <section class="mb-12">
      <div class="mb-3 flex flex-wrap items-center justify-between gap-3">
        <h2 class="text-[22px] leading-tight tracking-[-0.03em]">
          {props.showHost ? host(props.account.server) : "Your sites"}
        </h2>
        <Show when={!props.account.user.demo}>
          <div class="flex flex-wrap gap-2">
            <Show when={waiting().length > 1}>
              <Button
                size="sm"
                disabled={updating() !== undefined}
                onClick={() => void update(waiting())}
              >
                Update all {waiting().length}
              </Button>
            </Show>
            <Link
              to="/sites/$server/manage"
              params={{ server: accountKey(props.account) }}
              class={buttonVariants({ variant: "outline", size: "sm" })}
            >
              Add or remove sites
            </Link>
          </div>
        </Show>
      </div>
      <Switch>
        <Match when={list.error}>
          <Failure error={list.error} retry={() => void refetch()} />
        </Match>
        <Match when={list()}>
          {(extensions) => (
            <Show
              when={extensions().length > 0}
              fallback={
                <p class="max-w-2xl text-[15px] text-muted-foreground">
                  No sites yet. Add one to search it and read its series here.
                </p>
              }
            >
              <Show when={updateError()}>
                <div class="mb-4 max-w-2xl">
                  <Failure error={updateError()} />
                </div>
              </Show>
              <ul class="max-w-2xl divide-y border-y">
                <For each={extensions()}>
                  {(extension) => (
                    <li class="flex items-center gap-3">
                      <Link
                        to="/sites/$server/$extensionId"
                        params={{ server: accountKey(props.account), extensionId: extension.id }}
                        class={cn(
                          row,
                          "min-w-0 flex-1 py-3.5 lg:py-3 [&>svg:first-child]:size-6 [&>svg:first-child]:shrink-0 [&>svg:first-child]:text-link",
                        )}
                      >
                        <Globe />
                        <span class="min-w-0 flex-1">
                          <span class="block truncate text-[17px] lg:text-[15px]">
                            {extension.name}
                          </span>
                          <span class="block truncate text-[13px] text-muted-foreground">
                            Version {extension.version} · {extension.sites.map(siteHost).join(", ")}
                          </span>
                        </span>
                        <Show when={!extension.usable}>
                          <Badge variant="destructive">Turned off</Badge>
                        </Show>
                        <ChevronRight class="lg:hidden" />
                      </Link>
                      <Show when={extension.usable && extension.update}>
                        {(version) => (
                          <button
                            type="button"
                            class={cn(
                              badgeVariants({ variant: "butter" }),
                              "cursor-pointer disabled:cursor-default disabled:opacity-60",
                            )}
                            disabled={updating() !== undefined}
                            onClick={() => void update([extension])}
                          >
                            {updating() === extension.id ? "Updating…" : `Update to ${version()}`}
                            <span class="sr-only">, {extension.name}</span>
                          </button>
                        )}
                      </Show>
                    </li>
                  )}
                </For>
              </ul>
            </Show>
          )}
        </Match>
        <Match when={true}>
          <div class="max-w-2xl divide-y border-y" aria-hidden="true">
            <For each={[0, 1]}>
              {() => (
                <div class="flex items-center gap-3.5 py-4">
                  <Skeleton class="size-6 rounded-full" />
                  <Skeleton class="h-4 w-48" />
                </div>
              )}
            </For>
          </div>
        </Match>
      </Switch>

      <For each={followed() ?? []}>
        {(library) => (
          <NewChapters account={props.account} libraryId={library.id} name={library.name} />
        )}
      </For>
    </section>
  )
}

function NewChapters(props: { account: Account; libraryId: number; name: string }) {
  const [latest] = createResource(
    () => ({ account: props.account, libraryId: props.libraryId }),
    ({ account, libraryId }) => recentlyAdded(account, { libraryId, limit: 20 }),
  )
  return (
    <div class="mt-10">
      <Switch>
        <Match when={latest()}>
          {(page) => (
            <Show when={page().items.length > 0}>
              <Shelf title={`New in ${props.name}`}>
                <For each={page().items}>
                  {(publication) => (
                    <ShelfItem
                      to={{ server: accountKey(props.account), read: publication.id }}
                      cover={
                        <Cover
                          account={props.account}
                          path={publication.hasCover ? coverPath(publication) : undefined}
                          title={publicationTitle(publication)}
                        />
                      }
                      title={publicationTitle(publication)}
                      detail={seriesTitle(publication)}
                    />
                  )}
                </For>
              </Shelf>
            </Show>
          )}
        </Match>
        <Match when={latest.loading}>
          <ShelfPlaceholder />
        </Match>
      </Switch>
    </div>
  )
}
