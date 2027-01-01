import { Match, Show, Switch, createMemo, createSignal, onCleanup } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { useParams } from "@tanstack/solid-router"
import { AlertCircle, Search as SearchIcon } from "../../components/icons.tsx"
import { ApiError } from "../../api.ts"
import { Alert } from "../../components/ui/alert.tsx"
import { Button } from "../../components/ui/button.tsx"
import { TextField, TextFieldInput, TextFieldLabel } from "../../components/ui/text-field.tsx"
import { accountKey } from "../accounts.ts"
import { Breadcrumbs, Screen } from "../AppShell.tsx"
import { coverPath, librarySeries, search } from "../client.ts"
import { Cover } from "../Cover.tsx"
import { createPagedList } from "../paged.ts"
import { GridItem, GridPlaceholder, LongCoverGrid, matchCount } from "../Shelf.tsx"
import { publicationTitle, seriesTitle, titleFromFileName } from "../titles.ts"
import { readableLibraries, accountProblem, routeAccount } from "./data.ts"

const pageSize = 60

/** A library's series in a grid, with a search of the library above them. */
export function Library() {
  const params = useParams({ from: "/app/shared/$server/libraries/$libraryId" })
  const account = createMemo(() => {
    try {
      return routeAccount(params().server)
    } catch {
      return undefined
    }
  })
  const libraryId = () => Number(params().libraryId)
  const [library] = createResource(
    () => account(),
    async (current) => (await readableLibraries(current)).find((l) => l.id === libraryId()),
  )

  const [typed, setTyped] = createSignal("")
  const [query, setQuery] = createSignal("")
  let timer: ReturnType<typeof setTimeout> | undefined
  onCleanup(() => clearTimeout(timer))
  // Searching follows typing, a moment after it pauses.
  const type = (value: string) => {
    setTyped(value)
    clearTimeout(timer)
    timer = setTimeout(() => setQuery(value.trim()), 250)
  }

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
      <Show
        when={account()}
        fallback={
          <Alert variant="destructive">
            <AlertCircle />
            <p>{accountProblem(params().server).message}</p>
          </Alert>
        }
      >
        {(current) => (
          <>
            <TextField
              value={typed()}
              onChange={type}
              class="relative mb-8 block max-w-md [&>svg]:absolute [&>svg]:top-1/2 [&>svg]:left-3.5 [&>svg]:size-[18px] [&>svg]:-translate-y-1/2 [&>svg]:text-muted-foreground"
            >
              <SearchIcon />
              <TextFieldLabel class="sr-only">Search {name()}</TextFieldLabel>
              <TextFieldInput type="search" class="ps-10" placeholder={`Search ${name()}`} />
            </TextField>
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
                    <Show when={series.state() === "failed"}>
                      <div class="mt-8">
                        <Failure error={series.error()} retry={series.retry} />
                      </div>
                    </Show>
                    <div ref={series.sentinel} class="h-px" />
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
                  <Show when={found.state() === "failed"}>
                    <div class="mt-8">
                      <Failure error={found.error()} retry={found.retry} />
                    </div>
                  </Show>
                  <div ref={found.sentinel} class="h-px" />
                </Match>
              </Switch>
            </Show>
          </>
        )}
      </Show>
    </Screen>
  )
}

/**
 * Why something didn't load. With `retry` it offers to try again, unless
 * the server said that can't help: it's gone, or it needs a sign-in.
 */
export function Failure(props: { error: unknown; retry?: () => void }) {
  const canHelp = () =>
    !(props.error instanceof ApiError && [401, 403, 404].includes(props.error.status))
  return (
    <div class="grid gap-4">
      <Alert variant="destructive">
        <AlertCircle />
        <p>
          {props.error instanceof Error ? props.error.message : "Something went wrong. Try again."}
        </p>
      </Alert>
      <Show when={props.retry && canHelp()}>
        <Button variant="outline" class="justify-self-start" onClick={() => props.retry!()}>
          Try again
        </Button>
      </Show>
    </div>
  )
}
