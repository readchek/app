import { For, Match, Show, Switch } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { Link } from "@tanstack/solid-router"
import { Failure } from "../../components/Notice.tsx"
import { Books, ChevronRight } from "../../components/icons.tsx"
import { buttonVariants } from "../../components/ui/button.tsx"
import { Skeleton } from "../../components/ui/skeleton.tsx"
import { type Account, accountKey, accounts, host } from "../accounts.ts"
import { Screen, row } from "../AppShell.tsx"
import { cn } from "../../lib/cn.ts"
import { SignedOutServers } from "../SignedOut.tsx"
import { readableLibraries } from "./data.ts"

/** Shared: the libraries on every server you're signed in to. */
export function Shared() {
  const signedIn = () => accounts().filter((a) => !a.expired)
  return (
    <Screen title="Shared" lead="The libraries your Chek servers share with you." narrow>
      <SignedOutServers />
      <For each={signedIn()}>
        {(account) => <ServerLibraries account={account} showHost={signedIn().length > 1} />}
      </For>
    </Screen>
  )
}

function ServerLibraries(props: { account: Account; showHost: boolean }) {
  const [list, { refetch }] = createResource(() => props.account, readableLibraries)

  return (
    <section class="mb-10">
      <Show when={props.showHost}>
        <h2 class="mb-1 text-[22px] leading-tight tracking-[-0.03em]">
          {host(props.account.server)}
        </h2>
      </Show>
      <Switch>
        <Match when={list.error}>
          <Failure
            class="mt-3"
            error={list.error}
            otherwise="Couldn't load its libraries."
            retry={() => void refetch()}
          />
        </Match>
        <Match when={list()}>
          {(libraries) => (
            <Show
              when={libraries().length > 0}
              fallback={
                <p class="mt-2 text-[15px] text-muted-foreground">
                  <Show
                    when={props.account.user.role === "admin"}
                    fallback="No libraries yet. They show up here once the server's admin adds one and gives you access."
                  >
                    No libraries yet.{" "}
                    <Link
                      to="/admin/libraries/new"
                      search={{ server: props.account.server }}
                      class={buttonVariants({ variant: "link", size: "inline" })}
                    >
                      Add a library
                    </Link>{" "}
                    in the admin panel, and it shows up here.
                  </Show>
                </p>
              }
            >
              <ul class="divide-y border-y">
                <For each={libraries()}>
                  {(library) => (
                    <li>
                      <Link
                        to="/shared/$server/libraries/$libraryId"
                        params={{
                          server: accountKey(props.account),
                          libraryId: String(library.id),
                        }}
                        class={cn(
                          row,
                          "py-4 text-[17px] lg:py-3 lg:text-[15px] [&>svg:first-child]:size-6 [&>svg:first-child]:text-link",
                        )}
                      >
                        <Books />
                        <span class="min-w-0 flex-1 truncate">{library.name}</span>
                        <ChevronRight class="lg:hidden" />
                      </Link>
                    </li>
                  )}
                </For>
              </ul>
            </Show>
          )}
        </Match>
        <Match when={true}>
          <div class="divide-y border-y" aria-hidden="true">
            <For each={[0, 1, 2]}>
              {() => (
                <div class="flex items-center gap-3.5 py-4">
                  <Skeleton class="size-6 rounded" />
                  <Skeleton class="h-4 w-40" />
                </div>
              )}
            </For>
          </div>
        </Match>
      </Switch>
    </section>
  )
}
