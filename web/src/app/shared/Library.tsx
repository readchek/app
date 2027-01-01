import { Match, Show, Switch, createMemo, createSignal } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { useNavigate, useParams, useSearch } from "@tanstack/solid-router"
import { Failure } from "../../components/Notice.tsx"
import { accountKey } from "../accounts.ts"
import { Breadcrumbs, Screen } from "../AppShell.tsx"
import { type SeriesSort, coverPath, librarySeries, search, seriesLetters } from "../client.ts"
import { Cover } from "../Cover.tsx"
import { createPagedList, forgetList } from "../paged.ts"
import { GridItem, GridPlaceholder, ListEnd, LongCoverGrid, matchCount } from "../Shelf.tsx"
import { SearchField } from "../SearchField.tsx"
import { SignedOut } from "../SignedOut.tsx"
import { publicationTitle, seriesTitle, titleFromFileName } from "../titles.ts"
import { readableLibraries, createRouteAccount } from "./data.ts"
import { LetterMenu, SortMenu } from "./SeriesOrder.tsx"

const pageSize = 60

/** A library's series in a grid, with a search of the library above them. */
export function Library() {
  const params = useParams({ from: "/app/shared/$server/libraries/$libraryId" })
  const order = useSearch({ from: "/app/shared/$server/libraries/$libraryId" })
  const navigate = useNavigate()
  const account = createRouteAccount(() => params().server)
  const libraryId = () => Number(params().libraryId)
  const [library] = createResource(
    () => account(),
    async (current) => (await readableLibraries(current)).find((l) => l.id === libraryId()),
  )

  const [query, setQuery] = createSignal("")

  const listName = (key: string, id: number, sort?: string, from?: string) =>
    `library:${key}:${id}:${sort ?? ""}:${from ?? ""}`
  const series = createPagedList(
    () =>
      account() && !query()
        ? { account: account()!, id: libraryId(), sort: order().sort, from: order().from }
        : undefined,
    (key, cursor, signal) =>
      librarySeries(
        key.account,
        key.id,
        { sort: key.sort, from: key.from, cursor, limit: pageSize },
        signal,
      ),
    (key) => listName(accountKey(key.account), key.id, key.sort, key.from),
  )
  const found = createPagedList(
    () => (account() && query() ? { account: account()!, id: libraryId(), q: query() } : undefined),
    (key, cursor, signal) =>
      search(key.account, { q: key.q, libraryId: key.id, cursor, limit: pageSize }, signal),
  )

  // Only a server that lists the letters can sort at all.
  const [letters] = createResource(
    () => account() && { account: account()!, id: libraryId() },
    (key) => seriesLetters(key.account, key.id).catch(() => undefined),
  )
  // Once shown they stay, so they don't go while a new order loads.
  const sortable = createMemo(
    (was: boolean) => was || !!order().sort || !!order().from || series.items().length > 1,
    false,
  )
  const long = createMemo(
    (was: boolean) => was || !!order().from || series.items().length >= pageSize,
    false,
  )
  const arrange = (sort: SeriesSort, from?: string) => {
    const next = sort === "title" ? (from ? { from } : {}) : { sort }
    // Chosen anew it's asked for anew, since reading moves the order.
    if (sort !== "title") forgetList(listName(params().server, libraryId(), sort))
    void navigate({
      to: "/shared/$server/libraries/$libraryId",
      params: params(),
      search: next,
      replace: true,
      resetScroll: false,
    })
  }

  const name = () => library()?.name ?? ""

  return (
    <Screen
      title={name() || (library.loading ? "" : "Library")}
      back={<Breadcrumbs trail={[{ label: "Shared", to: { to: "/shared" } }]} />}
    >
      <Show when={account()} fallback={<SignedOut server={params().server} />}>
        {(current) => (
          <>
            <div class="flex items-start justify-between gap-2">
              <SearchField name={name()} delay={250} onSearch={setQuery} />
              <Show when={letters()?.length && sortable()}>
                <div class="flex h-12 items-center" classList={{ invisible: !!query() }}>
                  <Show when={!order().sort && long() && letters()!.length > 1}>
                    <LetterMenu
                      letters={letters()!}
                      from={order().from}
                      onFrom={(from) => arrange("title", from)}
                    />
                  </Show>
                  <SortMenu sort={order().sort ?? "title"} onSort={(sort) => arrange(sort)} />
                </div>
              </Show>
            </div>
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
                  <Match
                    when={listName(accountKey(current()), libraryId(), order().sort, order().from)}
                    keyed
                  >
                    {(list) => (
                      <>
                        <LongCoverGrid each={series.items()} name={list}>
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
                      </>
                    )}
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
