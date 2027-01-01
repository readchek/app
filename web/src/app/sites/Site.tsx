import { Match, Show, Switch, createSignal } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { useNavigate, useParams, useSearch } from "@tanstack/solid-router"
import { Failure } from "../../components/Notice.tsx"
import { accountKey } from "../accounts.ts"
import { Breadcrumbs, Screen } from "../AppShell.tsx"
import { Cover } from "../Cover.tsx"
import { createPagedList } from "../paged.ts"
import { GridItem, GridPlaceholder, LongCoverGrid, matchCount } from "../Shelf.tsx"
import { SearchField } from "../SearchField.tsx"
import { SignedOut } from "../SignedOut.tsx"
import { createRouteAccount } from "../shared/data.ts"
import { siteInfo, siteSeriesPage } from "./data.ts"
import { SiteFailure } from "./SiteFailure.tsx"

/** A site: the series it shows first, or the ones matching a search of it. */
export function Site() {
  const navigate = useNavigate()
  const params = useParams({ from: "/app/sites/$server/$extensionId" })
  const search = useSearch({ from: "/app/sites/$server/$extensionId" })
  const account = createRouteAccount(() => params().server)
  const [info, { refetch }] = createResource(
    () => account() && { account: account()!, id: params().extensionId },
    ({ account, id }) => siteInfo(account, id),
  )

  const [query, setQuery] = createSignal((search().q ?? "").trim())
  const find = (query: string) => {
    setQuery(query)
    void navigate({
      to: "/sites/$server/$extensionId",
      params: params(),
      search: query ? { q: query } : {},
      replace: true,
    })
  }

  const series = createPagedList(
    () => account() && { account: account()!, id: params().extensionId, q: query() || undefined },
    (key, cursor, signal) => siteSeriesPage(key.account, key.id, key.q, cursor, signal),
    (key) => `site:${accountKey(key.account)}:${key.id}:${key.q ?? ""}`,
  )

  const name = () => info()?.name ?? ""

  return (
    <Screen
      title={name() || (info.loading ? "" : "Site")}
      back={<Breadcrumbs trail={[{ label: "Sites", to: { to: "/sites" } }]} />}
    >
      <Show when={account()} fallback={<SignedOut server={params().server} />}>
        {(current) => (
          <>
            {/* Each search reaches the site itself, so it waits a little longer than a library's. */}
            <SearchField name={name()} initial={search().q} delay={400} onSearch={find} />
            <Switch>
              <Match when={info.error}>
                <Failure error={info.error} retry={() => void refetch()} />
              </Match>
              <Match when={series.state() === "failed" && series.items().length === 0}>
                <SiteFailure
                  account={current()}
                  site={info()}
                  error={series.error()}
                  retry={series.retry}
                />
              </Match>
              <Match when={series.items().length === 0 && series.state() === "loading"}>
                <GridPlaceholder />
              </Match>
              <Match when={series.items().length === 0}>
                <p role="status" class="text-[15px] text-muted-foreground">
                  {query()
                    ? `Nothing on ${name()} matches “${query()}”.`
                    : `${name()} has nothing to show yet. Search it for a series.`}
                </p>
              </Match>
              <Match when={true}>
                <p class="sr-only" role="status">
                  {query() && series.state() !== "loading" ? matchCount(series.items().length) : ""}
                </p>
                <LongCoverGrid each={series.items()}>
                  {(item) => (
                    <GridItem
                      to={{
                        server: accountKey(current()),
                        site: params().extensionId,
                        siteSeries: item.id,
                      }}
                      cover={
                        <Cover
                          account={current()}
                          path={item.coverUrl ?? undefined}
                          title={item.title}
                        />
                      }
                      title={item.title}
                    />
                  )}
                </LongCoverGrid>
                <Show when={series.state() === "failed"}>
                  <div class="mt-8">
                    <SiteFailure
                      account={current()}
                      site={info()}
                      error={series.error()}
                      retry={series.retry}
                    />
                  </div>
                </Show>
                <div ref={series.sentinel} class="h-px" />
              </Match>
            </Switch>
          </>
        )}
      </Show>
    </Screen>
  )
}
