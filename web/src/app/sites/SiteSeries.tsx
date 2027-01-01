import { For, Match, Show, Switch, createEffect, createMemo, createSignal, untrack } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { Link, useNavigate, useParams, useSearch } from "@tanstack/solid-router"
import { Failure } from "../../components/Notice.tsx"
import { ArrowUpDown, Bookmark, Check, Ellipsis } from "../../components/icons.tsx"
import { Badge } from "../../components/ui/badge.tsx"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuGroup,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "../../components/ui/dropdown-menu.tsx"
import {
  Select,
  SelectContent,
  SelectItem,
  SelectLabel,
  SelectTrigger,
  SelectValue,
} from "../../components/ui/select.tsx"
import { Skeleton } from "../../components/ui/skeleton.tsx"
import { cn } from "../../lib/cn.ts"
import { type Account, accountKey } from "../accounts.ts"
import { Breadcrumbs, Screen, row } from "../AppShell.tsx"
import { Cover } from "../Cover.tsx"
import { createPagedList } from "../paged.ts"
import { paragraphs } from "../shared/Book.tsx"
import { SignedOut } from "../SignedOut.tsx"
import { Detail, DetailPlaceholder } from "../shared/Series.tsx"
import { useTitle } from "../title.ts"
import { createRouteAccount } from "../shared/data.ts"
import {
  type ChapterOrder,
  type RemoteChapter,
  type RemoteRelease,
  type RemoteSeries,
  setReleaseGroup,
  siteChapters,
  siteSeries,
} from "./api.ts"
import { chapterPage, chaptersBefore, siteInfo } from "./data.ts"
import { AddToLibrary } from "./AddToLibrary.tsx"
import { follow, followed, sawSeries, seriesRef, unfollow } from "./follows.ts"
import { releaseIds } from "./newChapters.ts"
import {
  type MarkedChapter,
  chapterProgression,
  lastInSeries,
  markFinished,
  markUnread,
  saveOrder,
  savedOrder,
} from "./positions.ts"
import { type ChapterRange, chapterRanges, rangeStart } from "./ranges.ts"
import { SiteFailure } from "./SiteFailure.tsx"
import { chapterTitle, publishedOn, statusLabel } from "./titles.ts"

/** A series on a site: what the site says about it, the button that picks up where you are, and its chapters. */
export function SiteSeries() {
  const params = useParams({ from: "/app/sites/$server/$extensionId/series" })
  const search = useSearch({ from: "/app/sites/$server/$extensionId/series" })
  const account = createRouteAccount(() => params().server)
  const extensionId = () => params().extensionId
  const seriesId = () => search().id

  const [info] = createResource(
    () => account() && { account: account()!, id: extensionId() },
    ({ account, id }) => siteInfo(account, id),
  )
  const [series, { refetch }] = createResource(
    () => account() && { account: account()!, id: extensionId(), seriesId: seriesId() },
    ({ account, id, seriesId }) => siteSeries(account, id, seriesId),
  )

  useTitle(() => (!account() || series.error ? "Series didn't open" : series()?.title))

  return (
    <Screen
      title=""
      back={
        <Breadcrumbs
          trail={[
            { label: "Sites", to: { to: "/sites" } },
            ...(info()
              ? [
                  {
                    label: info()!.name,
                    to: {
                      to: "/sites/$server/$extensionId" as const,
                      params: { server: params().server, extensionId: extensionId() },
                    },
                  },
                ]
              : []),
          ]}
        />
      }
      detail
    >
      <Switch>
        <Match when={!account()}>
          <SignedOut server={params().server} />
        </Match>
        <Match when={series.error}>
          <SiteFailure
            account={account()!}
            site={info()}
            error={series.error}
            retry={() => void refetch()}
          />
        </Match>
        <Match when={series()} keyed>
          {(found) => (
            <SeriesBody account={account()!} extensionId={extensionId()} series={found} />
          )}
        </Match>
        <Match when={true}>
          <DetailPlaceholder />
        </Match>
      </Switch>
    </Screen>
  )
}

interface GroupOption {
  value: string
  /** The group to ask for, or null for whichever release is best. */
  name: string | null
  label: string
}

function SeriesBody(props: { account: Account; extensionId: string; series: RemoteSeries }) {
  const server = accountKey(props.account)
  const navigate = useNavigate()
  const [info] = createResource(() => siteInfo(props.account, props.extensionId))
  const ref = seriesRef(props.account, props.extensionId, props.series)
  // What was new when the screen opened stays marked while you look at it.
  const fresh = new Set(followed(ref)?.unseen.flatMap((chapter) => chapter.ids))
  // Where the list starts, after a jump into a long series.
  const [listed, setListed] = createSignal<{ order: ChapterOrder; from: number }>({
    order: savedOrder(),
    from: 0,
  })
  const order = () => listed().order
  const changeOrder = () => {
    const next = order() === "asc" ? "desc" : "asc"
    saveOrder(next)
    setListed({ order: next, from: 0 })
  }
  const [counts, setCounts] = createSignal<{ total: number; chapterCount: number | null }>()
  const [preferred, setPreferred] = createSignal<string | null>(null)
  // The group the server has, to go back to when choosing another fails.
  let saved: string | null = null
  // Bumped when the preferred group changes, so the list is asked for again.
  const [picks, setPicks] = createSignal(0)
  const [expanded, setExpanded] = createSignal(false)

  const chapters = createPagedList(
    () => ({ ...listed(), picks: picks() }),
    (key, cursor, signal) =>
      chapterPage(
        props.account,
        props.extensionId,
        props.series.id,
        key.order,
        key.from,
        cursor,
        signal,
        (page) => {
          setCounts({ total: page.total, chapterCount: page.chapterCount })
          saved = page.preferredGroup
          setPreferred(page.preferredGroup)
        },
      ),
  )

  // The first chapter, for starting a series listed newest first.
  const [first] = createResource(
    () => ({ picks: picks() }),
    async () =>
      (
        await siteChapters(props.account, props.extensionId, {
          seriesId: props.series.id,
          order: "asc",
          limit: 1,
        })
      ).items[0],
  )

  // Opening the series is seeing its chapters: none are new from here.
  createEffect(() => {
    const total = counts()?.total
    if (total !== undefined) untrack(() => sawSeries(ref, total))
  })
  const toggleFollow = () => (followed(ref) ? unfollow(ref) : follow(ref, counts()?.total ?? null))

  const last = () => lastInSeries(server, props.extensionId, props.series.id)
  // Once the chapter you opened last is finished, reading on means the
  // one after it, as in the iOS app.
  const [afterLast] = createResource(
    () => {
      const place = last()
      return place && place.progression >= 1 ? place.chapterId : undefined
    },
    async (finished) =>
      (
        await siteChapters(props.account, props.extensionId, {
          seriesId: props.series.id,
          order: "asc",
          after: finished,
          limit: 1,
        })
      ).items[0],
  )
  const authors = () => props.series.contributors.map((person) => person.name)
  const facts = () =>
    [statusLabel(props.series.status), props.series.year ? String(props.series.year) : undefined]
      .filter(Boolean)
      .join(" · ")
  const summary = () => (props.series.summary ? paragraphs(props.series.summary) : [])

  // Every group seen releasing a chapter, for choosing whose releases come first.
  const groups = createMemo(() => {
    const names = new Set<string>()
    for (const chapter of chapters.items()) {
      for (const release of chapter.releases)
        if (release.releaseGroup) names.add(release.releaseGroup)
    }
    return [...names].sort((a, b) => a.localeCompare(b))
  })
  // The select shows nothing for an empty value, so every option has one.
  const groupOptions = (): GroupOption[] => [
    { value: "best", name: null, label: "Best release" },
    ...groups().map((name) => ({ value: `group:${name}`, name, label: name })),
  ]
  const [groupFailed, setGroupFailed] = createSignal(false)
  let lastPick = 0
  const chooseGroup = async (name: string | null) => {
    // The select shows the choice at once, and goes back if it wasn't saved.
    const ticket = ++lastPick
    setGroupFailed(false)
    setPreferred(name)
    let failed = false
    try {
      await setReleaseGroup(props.account, props.extensionId, props.series.id, name)
      saved = name
    } catch {
      failed = true
    }
    // Another choice made since has the last word.
    if (ticket !== lastPick) return
    setPreferred(saved)
    setGroupFailed(failed)
    // Asked for even after a failure, since an earlier choice may have saved.
    setPicks((n) => n + 1)
  }

  const ranges = createMemo(() => {
    const found = counts()
    const all = found ? chapterRanges(found.total, found.chapterCount) : []
    return order() === "asc" ? all : all.reverse()
  })
  const jump = (range: ChapterRange) =>
    setListed({ order: order(), from: rangeStart(range, counts()!.total, order()) })
  // The stretch just above the list, after a jump past it.
  const above = () =>
    listed().from > 0
      ? ranges().findLast((range) => rangeStart(range, counts()!.total, order()) < listed().from)
      : undefined

  const [markFailed, setMarkFailed] = createSignal(false)
  const markChapter = (chapter: RemoteChapter) => {
    setMarkFailed(false)
    // Marked past where you were, reading on starts after it.
    const place = last()
    const items = chapters.items()
    const at = (id: string) => items.findIndex((item) => releaseIds(item).includes(id))
    const opened = place ? at(place.chapterId) : -1
    const beyond =
      opened >= 0 && (order() === "asc" ? at(chapter.id) > opened : at(chapter.id) < opened)
    markFinished(ref, [marked(chapter)], !place || beyond)
  }
  const markPrevious = async (chapter: RemoteChapter) => {
    setMarkFailed(false)
    try {
      const before = await chaptersBefore(
        props.account,
        props.extensionId,
        props.series.id,
        chapter.id,
      )
      // You may already be at this chapter or past it.
      const ids = new Set(before.flatMap(releaseIds))
      const place = last()
      markFinished(ref, before.map(marked), !place || ids.has(place.chapterId))
    } catch {
      setMarkFailed(true)
    }
  }

  const chapterLink = (chapter: RemoteRelease) => ({
    to: "/chapter/$server/$extensionId" as const,
    params: { server, extensionId: props.extensionId },
    search: { series: props.series.id, chapter: chapter.id, title: chapterTitle(chapter) },
  })

  return (
    <Detail
      cover={
        <Cover
          account={props.account}
          path={props.series.coverUrl ?? undefined}
          title={props.series.title}
        />
      }
      heading={
        <>
          <h1 class="text-[30px] max-[359px]:text-[24px] leading-[1.05] tracking-[-0.04em] [overflow-wrap:anywhere] sm:text-[40px]">
            {props.series.title}
          </h1>
          <Show when={authors().length > 0}>
            <p class="mt-2 text-[17px] lg:text-[15px]">{authors().join(", ")}</p>
          </Show>
          <Show when={facts()}>
            <p class="mt-1 text-[15px] text-muted-foreground">{facts()}</p>
          </Show>
        </>
      }
      actions={
        <>
          <Switch>
            {/* A chapter just marked as unread leaves the one after it loaded. */}
            <Match when={(last()?.progression ?? 0) >= 1 && afterLast()}>
              {(chapter) => (
                <Link
                  {...chapterLink(chapter())}
                  class={buttonVariants({ class: "w-full sm:w-auto sm:px-8" })}
                >
                  <span class="truncate">Read {chapterTitle(chapter())}</span>
                </Link>
              )}
            </Match>
            <Match when={last()}>
              {(place) => (
                <Link
                  to="/chapter/$server/$extensionId"
                  params={{ server, extensionId: props.extensionId }}
                  search={{
                    series: props.series.id,
                    chapter: place().chapterId,
                    title: place().chapterTitle,
                  }}
                  class={buttonVariants({ class: "w-full sm:w-auto sm:px-8" })}
                >
                  <span class="truncate">Continue {place().chapterTitle}</span>
                </Link>
              )}
            </Match>
            <Match when={first()}>
              {(chapter) => (
                <Link
                  {...chapterLink(chapter())}
                  class={buttonVariants({ class: "w-full sm:w-auto sm:px-8" })}
                >
                  Start Reading
                </Link>
              )}
            </Match>
          </Switch>
          <Button variant="outline" class="w-full sm:w-auto" onClick={toggleFollow}>
            <Show when={followed(ref)} fallback={<Bookmark />}>
              <Check />
            </Show>
            {followed(ref) ? "Following" : "Follow"}
          </Button>
          <Show when={props.account.user.role === "admin" && !props.account.user.demo}>
            <AddToLibrary
              account={props.account}
              extensionId={props.extensionId}
              series={props.series}
            />
          </Show>
        </>
      }
      about={
        <>
          <Show when={props.series.tags.length > 0}>
            <ul class="mt-6 flex flex-wrap gap-2" aria-label="Genres and themes">
              <For each={props.series.tags}>
                {(tag) => (
                  <li>
                    <Badge variant="secondary">{tag}</Badge>
                  </li>
                )}
              </For>
            </ul>
          </Show>

          <Show when={summary().length > 0}>
            <div class="mt-8 text-[17px] leading-relaxed lg:text-[15px]">
              <div class={cn("grid gap-3", !expanded() && "line-clamp-4")}>
                <For each={summary()}>
                  {(text) => <p class="[overflow-wrap:anywhere]">{text}</p>}
                </For>
              </div>
              <Button
                variant="link"
                size="inline"
                class="mt-1 text-[15px]"
                aria-expanded={expanded()}
                onClick={() => setExpanded((now) => !now)}
              >
                {expanded() ? "Less" : "More"}
                <span class="sr-only"> about {props.series.title}</span>
              </Button>
            </div>
          </Show>
        </>
      }
    >
      <div class="flex flex-wrap items-center justify-between gap-3">
        <h2 class="text-[22px] leading-tight tracking-[-0.03em]">
          <Show when={counts()?.chapterCount} fallback="Chapters">
            {(count) => (count() === 1 ? "1 chapter" : `${count()} chapters`)}
          </Show>
        </h2>
        <div class="flex items-center gap-2">
          <Show when={groups().length > 1}>
            <Select<GroupOption>
              class="max-w-52"
              options={groupOptions()}
              optionValue="value"
              optionTextValue="label"
              value={groupOptions().find((option) => option.name === (preferred() ?? null))}
              onChange={(option) => option && void chooseGroup(option.name)}
              disallowEmptySelection
              gutter={6}
              itemComponent={(item) => (
                <SelectItem item={item.item}>{item.item.rawValue.label}</SelectItem>
              )}
            >
              <SelectLabel class="sr-only">Releases from</SelectLabel>
              <SelectTrigger>
                <SelectValue<GroupOption>>{(state) => state.selectedOption().label}</SelectValue>
              </SelectTrigger>
              <SelectContent />
            </Select>
          </Show>
          <Show when={ranges().length > 0}>
            <DropdownMenu placement="bottom-end">
              <DropdownMenuTrigger class={buttonVariants({ variant: "ghost", size: "sm" })}>
                Go to
                <span class="sr-only"> chapters</span>
              </DropdownMenuTrigger>
              <DropdownMenuContent class="max-h-80 min-w-36 overflow-y-auto">
                <For each={ranges()}>
                  {(range) => (
                    <DropdownMenuItem onSelect={() => jump(range)}>
                      {rangeLabel(range)}
                    </DropdownMenuItem>
                  )}
                </For>
              </DropdownMenuContent>
            </DropdownMenu>
          </Show>
          <Button variant="ghost" size="sm" onClick={changeOrder}>
            <ArrowUpDown />
            {order() === "asc" ? "Oldest first" : "Newest first"}
          </Button>
        </div>
      </div>
      <Show when={groupFailed()}>
        <Failure class="mt-4" error="Couldn't save whose releases come first. Try again." />
      </Show>

      <Show when={markFailed()}>
        <Failure
          class="mt-4"
          error="Couldn't read the earlier chapters, so none were marked. Try again."
        />
      </Show>

      <Show when={above()}>
        {(range) => (
          <Button variant="secondary" size="sm" class="mt-4" onClick={() => jump(range())}>
            Show chapters {rangeLabel(range())}
          </Button>
        )}
      </Show>

      <Switch>
        <Match when={chapters.state() === "failed" && chapters.items().length === 0}>
          <div class="mt-4">
            <SiteFailure
              account={props.account}
              site={info()}
              error={chapters.error()}
              retry={chapters.retry}
            />
          </div>
        </Match>
        <Match when={chapters.items().length === 0 && chapters.state() === "done"}>
          <p class="mt-4 text-[15px] text-muted-foreground">This series has no chapters yet.</p>
        </Match>
        <Match when={true}>
          <ul class="mt-3 divide-y border-y">
            <For each={chapters.items()}>
              {(chapter) => {
                const progression = () => chapterProgression(ref, releaseIds(chapter))
                const finished = () => (progression() ?? 0) >= 1
                const isNew = releaseIds(chapter).some((id) => fresh.has(id))
                return (
                  <li class="relative">
                    <Link
                      {...chapterLink(chapter)}
                      class={cn(row, "group py-3 pr-12 lg:py-2.5 lg:pr-12")}
                    >
                      <span class="grid min-w-0 flex-1 gap-0.5">
                        <span
                          class={cn(
                            "truncate text-[17px] lg:text-[15px]",
                            finished() && "text-muted-foreground",
                          )}
                        >
                          {chapterTitle(chapter)}
                        </span>
                        <span class="truncate text-sm text-muted-foreground">
                          {chapterDetail(chapter, progression())}
                        </span>
                      </span>
                      <Show when={isNew && progression() === undefined}>
                        <Badge>New</Badge>
                      </Show>
                      <Show when={progression() !== undefined && !finished()}>
                        <span
                          class="size-2 shrink-0 rounded-full bg-link"
                          role="img"
                          aria-label="Started"
                        />
                      </Show>
                    </Link>
                    <ChapterMenu
                      chapter={chapter}
                      finished={finished()}
                      started={progression() !== undefined}
                      first={chapter.id === first()?.id}
                      finish={() => markChapter(chapter)}
                      unread={() => markUnread(ref, releaseIds(chapter))}
                      finishPrevious={() => void markPrevious(chapter)}
                      open={(release) => void navigate(chapterLink(release))}
                    />
                  </li>
                )
              }}
            </For>
          </ul>
          <Show when={chapters.state() === "loading"}>
            <div class="divide-y" aria-hidden="true">
              <For each={[0, 1, 2, 3]}>
                {() => (
                  <div class="grid gap-2 py-3.5">
                    <Skeleton class="h-4 w-56" />
                    <Skeleton class="h-3 w-28" />
                  </div>
                )}
              </For>
            </div>
          </Show>
          <Show when={chapters.state() === "failed"}>
            <div class="mt-4">
              <SiteFailure
                account={props.account}
                site={info()}
                error={chapters.error()}
                retry={chapters.retry}
              />
            </div>
          </Show>
          <div ref={chapters.sentinel} class="h-px" />
        </Match>
      </Switch>
    </Detail>
  )
}

/** What else can be done with a chapter: marking it, and reading another release of it. */
function ChapterMenu(props: {
  chapter: RemoteChapter
  finished: boolean
  started: boolean
  /** Whether it's the series' first chapter, with none before it to mark. */
  first: boolean
  finish: () => void
  unread: () => void
  finishPrevious: () => void
  open: (release: RemoteRelease) => void
}) {
  return (
    <DropdownMenu placement="bottom-end">
      <DropdownMenuTrigger
        class={cn(
          buttonVariants({ variant: "ghost", size: "sm" }),
          "absolute top-1/2 right-0 size-10 -translate-y-1/2 px-0 text-muted-foreground lg:size-8 [&_svg]:size-[18px]",
        )}
      >
        <Ellipsis />
        <span class="sr-only">More for {chapterTitle(props.chapter)}</span>
      </DropdownMenuTrigger>
      <DropdownMenuContent class="max-h-96 max-w-72 overflow-y-auto">
        <Show when={!props.finished}>
          <DropdownMenuItem onSelect={props.finish}>Mark as finished</DropdownMenuItem>
        </Show>
        <Show when={props.started}>
          <DropdownMenuItem onSelect={props.unread}>Mark as unread</DropdownMenuItem>
        </Show>
        <Show when={!props.first}>
          <DropdownMenuItem onSelect={props.finishPrevious}>
            Mark previous as finished
          </DropdownMenuItem>
        </Show>
        <Show when={props.chapter.releases.length > 1}>
          <DropdownMenuSeparator />
          <DropdownMenuGroup>
            <DropdownMenuLabel>Read the release from</DropdownMenuLabel>
            <For each={props.chapter.releases}>
              {(release) => (
                <DropdownMenuItem onSelect={() => props.open(release)}>
                  <span class="min-w-0 truncate">{release.releaseGroup ?? "Unknown group"}</span>
                  <span class="shrink-0 text-muted-foreground">
                    {[release.official && "Official", publishedOn(release)]
                      .filter(Boolean)
                      .join(" · ")}
                  </span>
                </DropdownMenuItem>
              )}
            </For>
          </DropdownMenuGroup>
        </Show>
      </DropdownMenuContent>
    </DropdownMenu>
  )
}

function marked(chapter: RemoteChapter): MarkedChapter {
  return { ids: releaseIds(chapter), title: chapterTitle(chapter) }
}

function rangeLabel(range: ChapterRange): string {
  return range.first === range.last ? String(range.first) : `${range.first}–${range.last}`
}

/** Who released a chapter, when, and how far you are into it. */
function chapterDetail(chapter: RemoteChapter, progression: number | undefined): string {
  const when = publishedOn(chapter)
  const status =
    progression === undefined
      ? undefined
      : progression >= 1
        ? "Read"
        : `${Math.max(1, Math.round(progression * 100))}%`
  const others = chapter.releases.length > 1 ? `${chapter.releases.length} releases` : undefined
  return [chapter.releaseGroup, when, others, status].filter(Boolean).join(" · ")
}
