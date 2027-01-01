import { For, Match, Show, Switch } from "solid-js"
import { createResource } from "../../lib/resource.ts"
import { createTask } from "../../lib/task.ts"
import { Link, useParams } from "@tanstack/solid-router"
import { Failure, StatusNotice } from "../../components/Notice.tsx"
import { Spinner } from "../../components/icons.tsx"
import { buttonVariants } from "../../components/ui/button.tsx"
import { accountKey } from "../accounts.ts"
import { Breadcrumbs, type Crumb, Screen } from "../AppShell.tsx"
import { type PublicationDetail, coverPath, progress, publication } from "../client.ts"
import { Cover } from "../Cover.tsx"
import { saveFile } from "../files.ts"
import { SignedOut } from "../SignedOut.tsx"
import { useTitle } from "../title.ts"
import { progressCaption, publicationTitle, seriesTitle } from "../titles.ts"
import { createRouteAccount } from "./data.ts"
import { MarkMenu } from "./MarkMenu.tsx"
import { type Mark, isFinished, markBook } from "./marks.ts"
import { Detail, DetailPlaceholder, bookDetail } from "./Series.tsx"

const roles: Record<string, string> = {
  author: "Author",
  illustrator: "Illustrator",
  penciler: "Penciler",
  inker: "Inker",
  colorist: "Colorist",
  letterer: "Letterer",
  coverArtist: "Cover artist",
  editor: "Editor",
  translator: "Translator",
  contributor: "Contributor",
}

/** About a book: its cover, who made it, its description and details, and the button to read it. */
export function Book() {
  const params = useParams({ from: "/app/shared/$server/books/$publicationId" })
  const account = createRouteAccount(() => params().server)
  const [book, { refetch }] = createResource(
    () => account() && { account: account()!, id: Number(params().publicationId) },
    async ({ account, id }) => {
      const [detail, saved] = await Promise.all([publication(account, id), progress(account, id)])
      return { detail, saved }
    },
  )

  const marking = createTask()
  const mark = (as: Mark) =>
    marking.run(async () => {
      await markBook(account()!, Number(params().publicationId), as)
      await refetch()
    })

  const saving = createTask()
  // A comic whose pages come from a site or another server has no file, and
  // the demo has only what its books need to open.
  const canSave = (detail: PublicationDetail) =>
    detail.available && detail.format !== "remote" && !account()?.user.demo
  const save = (detail: PublicationDetail) =>
    saving.run(() =>
      saveFile(account()!, `/api/v1/publications/${detail.id}/file`, downloadName(detail)),
    )

  useTitle(() => {
    if (!account() || book.error) return "Book didn't open"
    return book() ? publicationTitle(book()!.detail) : undefined
  })

  const trail = (): Crumb[] => {
    const detail = book()?.detail
    const series = detail && seriesTitle(detail)
    return [
      { label: "Shared", to: { to: "/shared" } },
      ...(series && account()
        ? [
            {
              label: series,
              to: {
                to: "/shared/$server/series/$seriesId",
                params: { server: accountKey(account()!), seriesId: String(detail.series.id) },
              },
            } satisfies Crumb,
          ]
        : []),
    ]
  }

  return (
    <Screen title="" back={<Breadcrumbs trail={trail()} />} detail>
      <Switch>
        <Match when={!account()}>
          <SignedOut server={params().server} />
        </Match>
        <Match when={book.error}>
          <Failure error={book.error} retry={() => void refetch()} />
        </Match>
        <Match when={book.latest}>
          {(loaded) => {
            const detail = () => loaded().detail
            const authors = () =>
              detail()
                .contributors.filter((c) => c.role === "author")
                .map((c) => c.name)
            const status = () => progressCaption(loaded().saved)
            return (
              <Detail
                cover={
                  <Cover
                    account={account()!}
                    path={detail().hasCover ? coverPath(detail()) : undefined}
                    title={publicationTitle(detail())}
                  />
                }
                heading={
                  <>
                    <h1 class="text-[30px] max-[359px]:text-[24px] leading-[1.05] tracking-[-0.04em] [overflow-wrap:anywhere] sm:text-[40px]">
                      {publicationTitle(detail())}
                    </h1>
                    <Show when={authors().length > 0}>
                      <p class="mt-2 text-[17px] lg:text-[15px]">{authors().join(", ")}</p>
                    </Show>
                    <Show when={seriesTitle(detail())}>
                      <Link
                        to="/shared/$server/series/$seriesId"
                        params={{
                          server: accountKey(account()!),
                          seriesId: String(detail().series.id),
                        }}
                        class="mt-1 inline-block text-[15px] text-link hover:underline"
                      >
                        {seriesTitle(detail())}
                      </Link>
                    </Show>
                  </>
                }
                actions={
                  <div class="flex w-full min-w-0 items-center gap-2 sm:w-auto">
                    <Link
                      to="/read/$server/$publicationId"
                      params={{
                        server: accountKey(account()!),
                        publicationId: String(detail().id),
                      }}
                      class={buttonVariants({ class: "w-full sm:w-auto sm:px-8" })}
                    >
                      {status() && status() !== "Finished" ? `Continue · ${status()}` : "Read"}
                    </Link>
                    <MarkMenu
                      title={publicationTitle(detail())}
                      canFinish={!isFinished(loaded().saved)}
                      canUnread={Boolean(loaded().saved.locator)}
                      disabled={marking.busy() || saving.busy()}
                      onMark={(as) => void mark(as)}
                      onDownload={canSave(detail()) ? () => void save(detail()) : undefined}
                    />
                  </div>
                }
              >
                <Show when={marking.status()}>
                  <div class="mb-4">
                    <StatusNotice status={marking.status()} />
                  </div>
                </Show>
                <Show when={saving.busy()}>
                  <p role="status" class="mb-4 flex items-center gap-2.5 text-[15px]">
                    <Spinner class="size-[18px] text-link" />
                    Downloading…
                  </p>
                </Show>
                <Show when={saving.status()}>
                  <div class="mb-4">
                    <StatusNotice status={saving.status()} />
                  </div>
                </Show>
                <Show when={detail().description}>
                  {(description) => (
                    <div class="mb-10 grid gap-3 text-[17px] leading-relaxed lg:text-[15px]">
                      <For each={paragraphs(description())}>{(text) => <p>{text}</p>}</For>
                    </div>
                  )}
                </Show>
                <dl class="divide-y border-y text-[15px]">
                  <Row label="Kind" value={bookDetail(detail())} />
                  <For each={credits(detail().contributors)}>
                    {(credit) => <Row label={credit.label} value={credit.names} />}
                  </For>
                  <Row label="Publisher" value={detail().publisher} />
                  <Row label="Published" value={published(detail().published)} />
                  <Row label="Language" value={language(detail().language)} />
                </dl>
              </Detail>
            )
          }}
        </Match>
        <Match when={true}>
          <DetailPlaceholder />
        </Match>
      </Switch>
    </Screen>
  )
}

/** What a book's file is called once it's saved: its title, or its series and number, with what it is. */
function downloadName(detail: PublicationDetail): string {
  const title = publicationTitle(detail)
  const series = seriesTitle(detail)
  const name = series && !title.includes(series) ? `${series} - ${title}` : title
  // What Windows, the strictest, doesn't allow in a name.
  const safe = name.replace(/[<>:"/\\|?*\p{Cc}]+/gu, " ").trim()
  return `${safe.slice(0, 150) || detail.id}.${detail.format === "markdown" ? "md" : detail.format}`
}

/** Everyone credited other than the authors, one row per role, in the order the file first names each. */
function credits(contributors: { name: string; role: string | null }[]) {
  const byRole = new Map<string, string[]>()
  for (const person of contributors) {
    if (person.role === "author") continue
    const role = person.role ?? "contributor"
    byRole.set(role, [...(byRole.get(role) ?? []), person.name])
  }
  return [...byRole].map(([role, names]) => ({
    label: (roles[role] ?? "Contributor") + (names.length > 1 ? "s" : ""),
    names: names.join(", "),
  }))
}

function Row(props: { label: string; value: string | null | undefined }) {
  return (
    <Show when={props.value}>
      <div class="flex justify-between gap-6 py-3">
        <dt class="text-muted-foreground">{props.label}</dt>
        <dd class="min-w-0 text-end">{props.value}</dd>
      </div>
    </Show>
  )
}

// Descriptions can be HTML, as EPUB ones often are. Only their text is
// shown, a paragraph per block, so nothing from the file runs or loads.
export function paragraphs(description: string): string[] {
  const document = new DOMParser().parseFromString(description, "text/html")
  for (const element of document.querySelectorAll("br")) element.replaceWith("\n")
  for (const element of document.querySelectorAll("p, div, li, h1, h2, h3, h4")) {
    element.append("\n\n")
  }
  return (document.body.textContent ?? "")
    .split(/\n\s*\n/)
    .map((text) => text.replace(/\s+/g, " ").trim())
    .filter(Boolean)
}

function published(value: string | null): string | undefined {
  if (!value) return undefined
  const [year, month, day] = value.split("-").map(Number)
  if (!year) return value
  const date = new Date(Date.UTC(year, (month ?? 1) - 1, day ?? 1))
  return new Intl.DateTimeFormat(undefined, {
    year: "numeric",
    month: month ? "long" : undefined,
    day: day ? "numeric" : undefined,
    timeZone: "UTC",
  }).format(date)
}

export function language(tag: string | null): string | undefined {
  if (!tag) return undefined
  try {
    return new Intl.DisplayNames(undefined, { type: "language" }).of(tag) ?? tag
  } catch {
    return tag
  }
}
