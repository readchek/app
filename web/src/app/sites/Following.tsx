import { For, type JSX, Show, createEffect, createMemo, untrack } from "solid-js"
import { Link } from "@tanstack/solid-router"
import { BusyButton } from "../../components/BusyButton.tsx"
import { StatusNotice } from "../../components/Notice.tsx"
import { Badge } from "../../components/ui/badge.tsx"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import { cn } from "../../lib/cn.ts"
import { createTask } from "../../lib/task.ts"
import { type Account, accounts } from "../accounts.ts"
import { Breadcrumbs, Screen, row } from "../AppShell.tsx"
import { Cover } from "../Cover.tsx"
import { CoverGrid, type Destination, GridItem } from "../Shelf.tsx"
import { type SiteFollow, checkFollows, checking, follows, newCount, sawAll } from "./follows.ts"
import { publishedOn } from "./titles.ts"

/** A followed series as a cover on a shelf or in a grid, with how many of its chapters are new. */
export function followCard(item: { follow: SiteFollow; account: Account }): {
  to: Destination
  cover: JSX.Element
  title: string
  detail?: string
} {
  const { follow, account } = item
  return {
    to: { server: follow.server, site: follow.extensionId, siteSeries: follow.seriesId },
    cover: (
      <div class="relative">
        <Cover account={account} path={follow.coverUrl ?? undefined} title={follow.seriesTitle} />
        <Show when={follow.unseen.length > 0}>
          {/* The caption under it says the same. */}
          <Badge aria-hidden="true" class="absolute end-1.5 top-1.5">
            {follow.unseen.length}
          </Badge>
        </Show>
      </div>
    ),
    title: follow.seriesTitle,
    detail: newCount(follow),
  }
}

/** The site series you follow: every new chapter, newest first, then the series themselves. */
export function Following() {
  const signedIn = () => accounts().filter((account) => !account.expired)
  const followed = createMemo(() => follows(signedIn()))
  const newest = createMemo(() =>
    followed()
      .flatMap(({ follow, account }) =>
        follow.unseen.map((chapter) => ({ follow, account, chapter })),
      )
      // Chapters without a date come after the dated ones, series by series.
      .sort((a, b) => published(b.chapter.published) - published(a.chapter.published)),
  )
  const task = createTask()
  const checkNow = () =>
    task.run(async () => {
      const failed = await checkFollows(signedIn(), true)
      if (failed > 0)
        throw new Error(
          failed === 1
            ? "One series couldn't be checked. Its site may be down."
            : `${failed} series couldn't be checked. Their sites may be down.`,
        )
    })
  createEffect(() => {
    const accounts = signedIn()
    untrack(() => void checkFollows(accounts))
  })

  return (
    <Screen
      title="Following"
      lead="Series from sites, followed in this browser."
      back={<Breadcrumbs trail={[{ label: "Reading Now", to: { to: "/" } }]} />}
      actions={
        <Show when={followed().length > 0}>
          <div class="flex flex-wrap gap-2">
            <Show when={newest().length > 0}>
              <Button variant="outline" size="sm" onClick={() => sawAll(signedIn())}>
                Mark all as seen
              </Button>
            </Show>
            <BusyButton
              variant="outline"
              size="sm"
              busy={checking()}
              onClick={() => void checkNow()}
            >
              {checking() ? "Checking…" : "Check now"}
            </BusyButton>
          </div>
        </Show>
      }
    >
      <Show
        when={followed().length > 0}
        fallback={
          <p class="max-w-2xl text-[15px] text-muted-foreground">
            Series you follow appear here, with their new chapters.{" "}
            <Link to="/sites" class={buttonVariants({ variant: "link", size: "inline" })}>
              Open a site
            </Link>{" "}
            and choose Follow on a series.
          </p>
        }
      >
        <Show when={task.status()}>
          <div class="mb-6 max-w-2xl">
            <StatusNotice status={task.status()} />
          </div>
        </Show>
        <section class="mb-12">
          <h2 class="mb-3 text-[22px] leading-tight tracking-[-0.03em]">New chapters</h2>
          <Show
            when={newest().length > 0}
            fallback={
              <p role="status" class="text-[15px] text-muted-foreground">
                {checking() ? "Checking for new chapters…" : "No new chapters."}
              </p>
            }
          >
            <ul class="max-w-2xl divide-y border-y">
              <For each={newest()}>
                {({ follow, account, chapter }) => (
                  <li>
                    <Link
                      to="/chapter/$server/$extensionId"
                      params={{ server: follow.server, extensionId: follow.extensionId }}
                      search={{
                        series: follow.seriesId,
                        chapter: chapter.ids[0]!,
                        title: chapter.title,
                      }}
                      class={cn(row, "py-3")}
                    >
                      <div class="w-11 shrink-0">
                        <Cover
                          account={account}
                          path={follow.coverUrl ?? undefined}
                          title={follow.seriesTitle}
                        />
                      </div>
                      <span class="grid min-w-0 flex-1 gap-0.5">
                        <span class="truncate text-[17px] lg:text-[15px]">{chapter.title}</span>
                        <span class="truncate text-sm text-muted-foreground">
                          {[follow.seriesTitle, publishedOn(chapter)].filter(Boolean).join(" · ")}
                        </span>
                      </span>
                    </Link>
                  </li>
                )}
              </For>
            </ul>
          </Show>
        </section>
        <section>
          <h2 class="mb-4 text-[22px] leading-tight tracking-[-0.03em]">Series</h2>
          <CoverGrid>
            <For each={followed()}>{(item) => <GridItem {...followCard(item)} />}</For>
          </CoverGrid>
        </section>
      </Show>
    </Screen>
  )
}

/** When something came out, in milliseconds, or 0 when the site doesn't say. */
function published(date: string | null): number {
  return Date.parse(date ?? "") || 0
}
