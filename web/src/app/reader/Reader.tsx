import { type JSX, Match, type Resource, Show, Switch, onCleanup } from "solid-js"
import { ApiError } from "../../api.ts"
import { message } from "../../lib/message.ts"
import { createResource } from "../../lib/resource.ts"
import {
  DrmError,
  Epub,
  FictionBook,
  KindleBook,
  type Publication,
  TextBook,
  comicPageIndex,
} from "@readchek/reader"
import type { PdfDocument } from "@readchek/reader/pdf"
import { Link, useNavigate, useParams } from "@tanstack/solid-router"
import pdfWorker from "pdfjs-dist/build/pdf.worker.min.mjs?url"
import { Failure } from "../../components/Notice.tsx"
import { Spinner } from "../../components/icons.tsx"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import { type Account, accountByKey, accountKey } from "../accounts.ts"
import {
  type PageInfo,
  type PublicationDetail,
  type PublicationSummary,
  comicFormats,
  pagePath,
  pages,
  progress,
  publication,
  seriesPublications,
} from "../client.ts"
import { type ArrivingFile, forgetFile, openFile } from "../files.ts"
import { SignInLink } from "../SignedOut.tsx"
import { useTitle } from "../title.ts"
import { publicationTitle, seriesTitle } from "../titles.ts"
import { type BookSource, BookReader } from "./BookReader.tsx"
import { loadImage } from "../images.ts"
import { leaveFullScreen } from "./fullscreen.ts"
import { mainId } from "../ScreenFocus.tsx"
import { type ComicBook, ComicReader, type SeriesEntry, serverPages } from "./ComicReader.tsx"
import { type Opening, opening, serverPositions } from "./unsent.ts"
import { type Neighbor, type Neighbors, createReaderKeys, useCloseReader } from "./shared.tsx"

/** A publication open full screen, in the reader its format needs. */
export function Reader() {
  const params = useParams({ from: "/read/$server/$publicationId" })
  const navigate = useNavigate()
  const account = () => accountByKey(params().server)
  const id = () => Number(params().publicationId)

  const [opened, { refetch }] = createResource(
    () => {
      const current = account()
      return current && !current.expired && Number.isInteger(id())
        ? { account: current, id: id() }
        : undefined
    },
    async ({ account, id }) => {
      // Asked for together, since each answer is a trip to a server that can
      // be far away. Books that aren't comics answer with no pages.
      const pagesAsked = pages(account, id)
      const savedAsked = progress(account, id)
      // A publication that can't be opened says why itself.
      pagesAsked.catch(() => {})
      savedAsked.catch(() => {})
      // The page a comic opens at is asked for as soon as it's known, not
      // after everything else has answered. The reader then finds it on its way.
      void Promise.all([pagesAsked, savedAsked]).then(
        ([list, { locator }]) => {
          const finished = (locator?.locations?.totalProgression ?? 0) >= 1
          const first = finished ? 0 : (comicPageIndex(locator, list.length) ?? 0)
          const page = list[first]
          if (page) loadImage(account, pagePath(id, page.index)).catch(() => {})
        },
        () => {},
      )
      const detail = await publication(account, id)
      const [pageList, saved, beside, book] = await Promise.all([
        comicFormats.includes(detail.format) ? pagesAsked : [],
        savedAsked,
        // What's either side of it in its series. Reading goes on without.
        besideInSeries(account, detail).catch(() => ({ previous: undefined, next: undefined })),
        // Named as the iOS app names its download, since a text file's
        // name can become its title, and so the size of its pages.
        openBook(
          account,
          `/api/v1/publications/${id}/file`,
          detail.format,
          `${id}.${detail.format}`,
        ),
      ])
      return { account, detail, pages: pageList, place: opening(account, id, saved), beside, book }
    },
  )

  const openNext = (id: number) =>
    navigate({
      to: "/read/$server/$publicationId",
      params: { server: params().server, publicationId: String(id) },
      replace: true,
    })

  return (
    <ReadingScreen
      unit="book"
      server={params().server}
      account={account()}
      complete={Number.isInteger(id())}
      opened={opened}
      retry={refetch}
    >
      {(book) => (
        <Switch>
          <Match when={comicFormats.includes(book.detail.format)}>
            <ComicReader book={publicationComic(book, openNext)} />
          </Match>
          <Match when={book.book?.kind === "book" && book.book.publication} keyed>
            {(publication) => <BookReader book={publicationBook(book, publication, openNext)} />}
          </Match>
          <Match when={book.book?.kind === "pdf" && book.book.pdf} keyed>
            {(pdf) => <ComicReader book={withPdf(publicationComic(book, openNext), pdf)} />}
          </Match>
          <Match when={true}>
            <Message title="Book didn't open" text={laterFormat} />
          </Match>
        </Switch>
      )}
    </ReadingScreen>
  )
}

type Opened = {
  account: Account
  detail: PublicationDetail
  pages: PageInfo[]
  /** Where it opens: the server's place, or one left unsent in this browser. */
  place: Opening
  /** What's either side of it in its series; nothing when that couldn't be asked for. */
  beside: Beside
}

type Beside = { previous?: PublicationSummary; next?: PublicationSummary }

/** The publications either side of one in its series, however long the series is. */
async function besideInSeries(account: Account, detail: PublicationDetail): Promise<Beside> {
  const ask = async (order: "asc" | "desc") =>
    (
      await seriesPublications(account, detail.series.id, {
        cursor: String(detail.id),
        limit: 1,
        order,
      })
    ).items[0]
  const [next, previous] = await Promise.all([ask("asc"), ask("desc")])
  // A server from before `order` answers both with what's next, or with
  // nothing at the series' end, so there the list itself says.
  if (next?.id !== previous?.id) return { previous, next }
  const { items } = await seriesPublications(account, detail.series.id, { limit: 200 })
  const index = items.findIndex((item) => item.id === detail.id)
  return index < 0 ? { next } : { previous: items[index - 1], next: items[index + 1] }
}

/** What's either side of a publication in its series, when it has company there. */
function seriesNeighbors(opened: Opened, open: (id: number) => void): Neighbors | undefined {
  const { account, beside } = opened
  // A book alone in its series has nothing to go on to or back to.
  if (!beside.previous && !beside.next) return undefined
  const neighbor = (item: PublicationSummary | undefined): Neighbor | undefined =>
    item && {
      title: publicationTitle(item),
      open: () => open(item.id),
      prepare: () => {
        if (!comicFormats.includes(item.format)) return
        void pages(account, item.id).then(
          (list) => {
            warm(
              account,
              list.map((page) => pagePath(item.id, page.index)),
            )
          },
          () => {},
        )
      },
    }
  return {
    previous: neighbor(beside.previous),
    next: neighbor(beside.next),
    ending: "last",
    unit: "book",
  }
}

/** A publication's series, for moving around it from the reader. */
function seriesEntries(opened: Opened, open: (id: number) => void) {
  const { account, detail, beside } = opened
  if (!beside.previous && !beside.next) return undefined
  return async (): Promise<SeriesEntry[]> => {
    const entries: SeriesEntry[] = []
    let cursor: string | undefined
    // A bound, so a server that keeps answering can't keep this going for ever.
    for (let pages = 0; pages < 50; pages++) {
      const page = await seriesPublications(account, detail.series.id, { cursor, limit: 200 })
      for (const item of page.items) {
        entries.push({
          title: publicationTitle(item),
          current: item.id === detail.id,
          open: () => open(item.id),
        })
      }
      cursor = page.nextCursor
      if (!cursor) break
    }
    return entries
  }
}

/** A publication's pages, read with its place kept on the server. */
function publicationComic(opened: Opened, open: (id: number) => void): ComicBook {
  const { account, detail } = opened
  return {
    account,
    title: publicationTitle(detail),
    subtitle: seriesTitle(detail),
    pages: serverPages(
      account,
      opened.pages.map((page) => pagePath(detail.id, page.index)),
    ),
    start: opened.place.start,
    seriesKey: `${accountKey(account)}/${detail.series.id}`,
    direction: detail.readingDirection,
    positions: serverPositions(account, detail.id, opened.place),
    neighbors: seriesNeighbors(opened, open),
    series: seriesEntries(opened, open),
  }
}

/** A publication's book, read with its place kept on the server. */
function publicationBook(
  opened: Opened,
  book: Publication,
  open: (id: number) => void,
): BookSource {
  const { account, detail } = opened
  return {
    account,
    title: publicationTitle(detail),
    subtitle: seriesTitle(detail),
    publication: book,
    start: opened.place.start,
    positions: serverPositions(account, detail.id, opened.place),
    neighbors: seriesNeighbors(opened, open),
  }
}

const words = {
  book: {
    title: "Book didn't open",
    signIn: "Sign in to this book's server to read it.",
    incomplete: "This link is incomplete. Open the book from its library.",
    failed: "This book couldn't be opened.",
  },
  chapter: {
    title: "Chapter didn't open",
    signIn: "Sign in to this site's server to read it.",
    incomplete: "This link is incomplete. Open the chapter from its series.",
    failed: "This chapter couldn't be opened.",
  },
}

/** The full screen a book or a chapter opens in, saying why when it doesn't. */
export function ReadingScreen<T extends object>(props: {
  unit: keyof typeof words
  /** The server the address names, to sign in to. */
  server: string
  account: Account | undefined
  /** Whether the address says what to open. */
  complete: boolean
  opened: Resource<T>
  retry: () => void
  children: (opened: T) => JSX.Element
}) {
  const said = () => words[props.unit]
  onCleanup(leaveFullScreen)
  return (
    <main
      id={mainId}
      tabindex={-1}
      class="fixed inset-0 bg-background text-foreground outline-none"
    >
      <Switch>
        <Match when={!props.account || props.account.expired}>
          <Message title="Sign in to read" text={said().signIn} signIn={props.server} />
        </Match>
        <Match when={!props.complete}>
          <Message title={said().title} text={said().incomplete} />
        </Match>
        <Match when={!props.opened.loading && props.opened.error}>
          <Message
            title={said().title}
            text={message(props.opened.error, said().failed)}
            retry={isGone(props.opened.error) ? undefined : () => props.retry()}
          />
        </Match>
        {/* Keyed, so what's next in the series opens a fresh reader. */}
        <Match when={props.opened()} keyed>
          {(opened) => props.children(opened as T)}
        </Match>
        <Match when={true}>
          <p
            role="status"
            class="flex h-full items-center justify-center gap-2.5 text-muted-foreground"
          >
            <Spinner class="size-[18px] text-link" />
            Opening…
          </p>
        </Match>
      </Switch>
    </main>
  )
}

/** What's opened, with its pages drawn from a PDF. */
export const withPdf = (comic: ComicBook, pdf: PdfDocument): ComicBook => ({
  ...comic,
  fixedLayout: true,
  pages: pdf,
  toc: pdf.toc,
  release: () => void pdf.destroy(),
})

/** Loads the first of these pages, which the image cache keeps for when they're opened. */
export function warm(account: Account, paths: string[]) {
  for (const path of paths.slice(0, 3)) loadImage(account, path).catch(() => {})
}

/** Whether the server said there's nothing there, so that asking again can't help. */
const isGone = (error: unknown) => error instanceof ApiError && error.status === 404

/** What formats the reader doesn't know, such as a newer server's, say. */
export const laterFormat =
  "This kind of book doesn't open on the web yet. Comics, EPUB, MOBI, AZW3, FictionBook, PDF, plain text and Markdown do."

/** A book file, opened in the reader its format needs. */
export type OpenedFile =
  | { kind: "book"; publication: Publication }
  | { kind: "pdf"; pdf: PdfDocument }

const loadPdf = () =>
  import("@readchek/reader/pdf").catch(() => {
    // It says nothing about the book, whose file is kept.
    throw new ApiError("The PDF reader couldn't be loaded. Check your connection and try again.", 0)
  })

const pdfFiles = {
  worker: pdfWorker,
  cMaps: `${import.meta.env.BASE_URL}pdfjs/cmaps/`,
  standardFonts: `${import.meta.env.BASE_URL}pdfjs/standard_fonts/`,
  decoders: `${import.meta.env.BASE_URL}pdfjs/wasm/`,
}

const whole = (file: Blob | ArrivingFile) => (file instanceof Blob ? file : file.whole)

/**
 * Downloads a book, or the one kept from before, and opens it, when its
 * format reads on the web. Other formats give undefined.
 */
export async function openBook(
  account: Account,
  path: string,
  format: string,
  fileName: string,
): Promise<OpenedFile | undefined> {
  const open = opener(format, fileName)
  if (!open) return undefined
  // pdf.js loads only when a PDF opens, while its file does.
  if (format === "pdf") loadPdf().catch(() => {})
  const file = await openFile(account, path)
  try {
    return await open(file).catch(async (error: unknown) => {
      if (file instanceof Blob || error instanceof DrmError) throw error
      // Whatever went wrong may be in how the parts came, so the file has
      // the last word once it's all here.
      return open(await file.whole)
    })
  } catch (error) {
    if (error instanceof ApiError) throw error
    if (error instanceof DrmError) {
      throw new Error("This book is copy-protected and opens only in the app it was bought from.", {
        cause: error,
      })
    }
    await forgetFile(account, path)
    throw new Error(
      `This book couldn't be opened. Its file may be damaged: ${error instanceof Error ? error.message : "the reader can't read it."}`,
      { cause: error },
    )
  }
}

/** What opens a format's files, or undefined when the reader can't yet. */
function opener(
  format: string,
  fileName: string,
): ((file: Blob | ArrivingFile) => Promise<OpenedFile>) | undefined {
  const book = async (publication: Promise<Publication>): Promise<OpenedFile> => ({
    kind: "book",
    publication: await publication,
  })
  switch (format) {
    case "epub":
      return (file) => book(Epub.open(file))
    case "mobi":
    case "azw3":
      return async (file) => book(KindleBook.open(await whole(file)))
    case "fb2":
      return async (file) => book(FictionBook.open(await whole(file)))
    case "txt":
      return async (file) => book(TextBook.plainText(await whole(file), fileName))
    case "markdown":
      return async (file) => book(TextBook.markdown(await whole(file), fileName))
    case "pdf":
      return async (file) => {
        const { PdfDocument } = await loadPdf()
        return { kind: "pdf", pdf: await PdfDocument.open(await whole(file), pdfFiles) }
      }
  }
}

/** Says why the reader can't open something, with the way back. */
export function Message(props: {
  title: string
  text: string
  /** Opens it again, when that could help. */
  retry?: () => void
  /** Where to sign in, when that's what it needs. */
  signIn?: string
}) {
  useTitle(() => props.title)
  createReaderKeys({ close: useCloseReader() })
  // What failed without a connection opens by itself once it's back.
  if (!navigator.onLine) {
    const again = () => props.retry?.()
    addEventListener("online", again)
    onCleanup(() => removeEventListener("online", again))
  }
  return (
    <div class="mx-auto flex h-full max-w-md flex-col items-start justify-center gap-6 px-6">
      <Failure error={props.text} />
      <div class="flex flex-wrap gap-3">
        <Show when={props.retry}>
          {(retry) => <Button onClick={() => retry()()}>Try again</Button>}
        </Show>
        <Show when={props.signIn}>
          {(server) => (
            <SignInLink server={server()} class={buttonVariants()}>
              Sign in
            </SignInLink>
          )}
        </Show>
        <Link to="/" class={buttonVariants({ variant: "outline" })}>
          Back to Reading Now
        </Link>
      </div>
    </div>
  )
}
