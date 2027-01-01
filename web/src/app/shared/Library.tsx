import { Match, Show, Switch, createSignal } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { useParams } from "@tanstack/solid-router"
import { Failure } from "../../components/Notice.tsx"
import { accountKey } from "../accounts.ts"
import { Breadcrumbs, Screen } from "../AppShell.tsx"
import { coverPath, librarySeries, search } from "../client.ts"
import { Cover } from "../Cover.tsx"
import { createPagedList } from "../paged.ts"
import { GridItem, GridPlaceholder, ListEnd, LongCoverGrid, matchCount } from "../Shelf.tsx"
import { SearchField } from "../SearchField.tsx"
import { SignedOut } from "../SignedOut.tsx"
import { publicationTitle, seriesTitle, titleFromFileName } from "../titles.ts"
import { readableLibraries, createRouteAccount } from "./data.ts"

const pageSize = 60

/** A library's series in a grid, with a search of the library above them. */
export function Library() {
  const params = useParams({ from: "/app/shared/$server/libraries/$libraryId" })
  const account = createRouteAccount(() => params().server)
  const libraryId = () => Number(params().libraryId)
  const [library] = createResource(
    () => account(),
    async (current) => (await readableLibraries(current)).find((l) => l.id === libraryId()),
  )

  const [query, setQuery] = createSignal("")

  const series = createPagedList(
    () => (account() && !query() ? { account: account()!, id: libraryId() } : undefined),
    (key, cursor, signal) =>
      librarySeries(key.account, key.id, { cursor, limit: pageSize }, signal),
    (key) => `library:${accountKey(key.account)}:${key.id}`,
  )
  const found = createPagedList(
    () => (account() && query() ? { account: account()!, id: libraryId(), q: query() } : undefined),
    (key, cursor, signal) =>
      search(key.account, { q: key.q, libraryId: key.id, cursor, limit: pageSize }, signal),
  )

  const name = () => library()?.name ?? ""

  return (
    <Screen
      title={name() || (library.loading ? "" : "Library")}
      back={<Breadcrumbs trail={[{ label: "Shared", to: { to: "/shared" } }]} />}
    >
      <Show when={account()} fallback={<SignedOut server={params().server} />}>
        {(current) => (
          <>
            <SearchField name={name()} delay={250} onSearch={setQuery} />
            <Show
              when={query()}
              fallback={
                <Switch>
                  <Match when={series.state() === "failed" && series.items().length === 0}>
                    <Failure error={series.error()} retry={series.retry} />
                  </Match>
                  <Match when={series.items().length === 0 && series.state() === "loading"}>
                    <GridPlaceholder />
                  </Match>
                  <Match when={series.items().length === 0}>
                    <p class="text-[15px] text-muted-foreground">
                      Nothing in this library yet. Its books show up once a scan finds them.
                    </p>
                  </Match>
                  <Match when={true}>
                    <LongCoverGrid
                      each={series.items()}
                      name={`library:${accountKey(current())}:${libraryId()}`}
                    >
                      {(item) => {
                        const title = item.title.includes(" ")
                          ? item.title
                          : titleFromFileName(item.title)
                        return (
                          <GridItem
                            to={{ server: accountKey(current()), series: item.id }}
                            cover={
                              <Cover
                                account={current()}
                                path={
                                  item.coverPublicationId === null
                                    ? undefined
                                    : coverPath({ id: item.coverPublicationId })
                                }
                                title={title}
                              />
                            }
                            title={title}
                            detail={
                              item.publicationCount === 1
                                ? "1 book"
                                : `${item.publicationCount} books`
                            }
                          />
                        )
                      }}
                    </LongCoverGrid>
                    <ListEnd list={series} />
                  </Match>
                </Switch>
              }
            >
              <Switch>
                <Match when={found.state() === "failed" && found.items().length === 0}>
                  <Failure error={found.error()} retry={found.retry} />
                </Match>
                <Match when={found.items().length === 0 && found.state() === "loading"}>
                  <GridPlaceholder count={6} />
                </Match>
                <Match when={found.items().length === 0}>
                  <p role="status" class="text-[15px] text-muted-foreground">
                    Nothing in {name()} matches “{query()}”.
                  </p>
                </Match>
                <Match when={true}>
                  <p class="sr-only" role="status">
                    {found.state() === "loading" ? "" : matchCount(found.items().length)}
                  </p>
                  <LongCoverGrid each={found.items()}>
                    {(publication) => (
                      <GridItem
                        to={{ server: accountKey(current()), read: publication.id }}
                        cover={
                          <Cover
                            account={current()}
                            path={publication.hasCover ? coverPath(publication) : undefined}
                            title={publicationTitle(publication)}
                          />
                        }
                        title={publicationTitle(publication)}
                        detail={seriesTitle(publication)}
                      />
                    )}
                  </LongCoverGrid>
                  <ListEnd list={found} />
                </Match>
              </Switch>
            </Show>
          </>
        )}
      </Show>
    </Screen>
  )
}
