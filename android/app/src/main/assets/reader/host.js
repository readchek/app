// Drives Chek Reader for the web inside the Android app's WebView. The app
// calls `window.chek.*` with evaluateJavascript, and hears back through the
// `ChekHost` JavaScript interface, one JSON message at a time.
import { BookView, Epub, TextBook, DrmError } from "./index.js"

const host = window.ChekHost
const send = (type, data = {}) => host?.post(JSON.stringify({ type, ...data }))
const element = document.getElementById("book")
let view
let afterEnd
let commentsLabel = null
// A place asked for while the book is still opening, such as the server's, wins over the one it opened with.
let pendingPlace = null

/** One source chapter's HTML, read as a book of one document. */
class HtmlChapter {
    constructor(html, title) {
        const bytes = new TextEncoder().encode(html).length
        this.html = html
        this.metadata = { title: title ?? "", authors: [], language: null, readingProgression: "ltr" }
        this.readingOrder = [{ href: "chapter.html", type: "text/html", fixed: false, positions: Math.max(1, Math.ceil(bytes / 1024)) }]
        this.toc = []
    }
    async resource() { return new Blob([this.html], { type: "text/html" }) }
    has(path) { return path === "chapter.html" }
    typeOf() { return "text/html" }
    indexOf(path) { return path === "chapter.html" ? 0 : -1 }
    get positionCount() { return this.readingOrder[0].positions }
}

function endElement(text, title) {
    const end = document.createElement("div")
    end.className = "chek-end"
    const small = document.createElement("span")
    small.textContent = text
    end.appendChild(small)
    if (title) {
        const strong = document.createElement("strong")
        strong.textContent = title
        end.appendChild(strong)
    }
    return end
}

async function open(config) {
    view?.destroy()
    view = undefined
    pendingPlace = null
    try {
        const response = await fetch(config.url)
        if (!response.ok) throw new Error(`The file couldn't be read (${response.status}).`)
        const blob = await response.blob()
        let book
        switch (config.format) {
            case "epub": book = await Epub.open(blob); break
            case "txt": case "text": book = await TextBook.plainText(blob, config.fileName); break
            case "md": case "markdown": book = await TextBook.markdown(blob, config.fileName); break
            case "html": book = new HtmlChapter(await blob.text(), config.title); break
            default: throw new Error("Chek doesn't support this kind of file.")
        }
        send("opened", { toc: book.toc, title: book.metadata.title, rtl: book.metadata.readingProgression === "rtl", positionCount: book.positionCount })
        const ends = {}
        if (config.after) ends.after = afterEnd = endElement(config.after.label, config.after.title)
        showComments()
        if (config.before) ends.before = endElement(config.before.label, config.before.title)
        if (config.background) document.body.style.background = config.background
        // Coming back from the next chapter opens at the end; a book finished
        // before starts over, since its last page is no place to pick it up.
        const order = book.readingOrder
        const last = order[order.length - 1]
        const start = config.atEnd && last
            ? { href: last.href, type: last.type, locations: { progression: 1 } }
            : (config.start?.locations?.totalProgression ?? 0) >= 1 ? null : config.start ?? null
        const place = pendingPlace ?? start
        pendingPlace = null
        view = new BookView(element, book, {
            location: (place) => send("location", {
                locator: place.locator,
                page: place.page,
                pageCount: place.pageCount,
                position: place.position,
                positionCount: place.positionCount,
                chapter: place.chapter?.title ?? null,
                atStart: place.atStart,
                atEnd: place.atEnd,
                edge: place.edge,
            }),
            tap: () => send("tap"),
            end: () => send("end"),
            leave: (toward) => send("leave", { toward }),
            externalLink: (url) => send("link", { url }),
            error: (error) => send("error", { message: error instanceof Error ? error.message : String(error) }),
        }, { frameUrl: "frame/frame.html", preferences: config.preferences, ends }, place)
    } catch (error) {
        send("failed", { drm: error instanceof DrmError, message: error instanceof Error ? error.message : String(error) })
    }
}

// The chapter's comments, offered on its end page once they're known to be there.
function showComments() {
    if (!afterEnd) return
    let button = afterEnd.querySelector(".chek-comments")
    if (!commentsLabel) {
        button?.remove()
        return
    }
    if (!button) {
        button = document.createElement("button")
        button.className = "chek-comments"
        button.addEventListener("click", (event) => {
            event.stopPropagation()
            send("comments")
        })
        afterEnd.appendChild(button)
    }
    button.textContent = commentsLabel
}

window.chek = {
    setComments: (label) => {
        commentsLabel = label
        showComments()
    },
    open,
    next: () => view?.next(),
    previous: () => view?.previous(),
    goTo: (locator) => {
        if (view) return view.goTo(locator)
        pendingPlace = locator
    },
    goToHref: (href) => view?.goToHref(href),
    goToProgression: (total) => view?.goToProgression(total),
    chapterAt: (total) => send("chapterAt", { total, title: view?.chapterAt(total)?.title ?? null }),
    setPreferences: (preferences, background) => {
        if (background) document.body.style.background = background
        return view?.setPreferences(preferences)
    },
}

send("ready")
