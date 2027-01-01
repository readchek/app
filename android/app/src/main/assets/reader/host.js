// Drives Chek Reader for the web inside the Android app's WebView. The app
// calls `window.chek.*` with evaluateJavascript, and hears back through
// `ChekHost`, one JSON message at a time. The app gives `ChekHost` to this
// page only: a book's frames have another origin and never see it.
import { BookView, Epub, TextBook, DrmError } from "./index.js"

const host = window.ChekHost
const send = (type, data = {}) => host?.postMessage(JSON.stringify({ type, ...data }))
const element = document.getElementById("book")
let view
let afterEnd
let commentsLabel = null
// A place asked for while the book is still opening, such as the server's, wins over the one it opened with.
// Null is the beginning, and undefined that nothing was asked for.
let pendingPlace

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

const icons = {
    forward: "M16.17 13H4v-2h12.17l-5.59-5.59L12 4l8 8-8 8-1.41-1.41z",
    chat: "M4 4h16v12H5.17L4 17.17zm0-2c-1.1 0-1.99.9-1.99 2L2 22l4-4h14c1.1 0 2-.9 2-2V4c0-1.1-.9-2-2-2zm2 10h8v2H6zm0-3h12v2H6zm0-3h12v2H6z",
}

function icon(name) {
    const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg")
    svg.setAttribute("viewBox", "0 0 24 24")
    svg.setAttribute("aria-hidden", "true")
    const path = document.createElementNS("http://www.w3.org/2000/svg", "path")
    path.setAttribute("d", name)
    svg.appendChild(path)
    return svg
}

// The page's text color for each theme, as the app's ResolvedTheme.
const textColors = { light: "#1c1c1e", sepia: "#3b2f22", dark: "#e5e5e7" }

function setPageColors(background, theme) {
    const style = document.documentElement.style
    if (background) {
        document.body.style.background = background
        style.setProperty("--chek-page", background)
    }
    if (theme && textColors[theme]) style.setProperty("--chek-text", textColors[theme])
}

function endElement(text, title, toward) {
    const end = document.createElement("div")
    end.className = "chek-end"
    const body = document.createElement("div")
    body.className = "chek-end-body"
    end.appendChild(body)
    const small = document.createElement("span")
    small.className = "chek-end-label"
    small.textContent = text
    body.appendChild(small)
    if (title) {
        const strong = document.createElement("strong")
        strong.textContent = title
        body.appendChild(strong)
        if (toward === "after") {
            // Turning on opens it too, but a button says so without a guess.
            const button = document.createElement("button")
            button.className = "chek-read-on"
            button.textContent = "Read On"
            button.appendChild(icon(icons.forward))
            button.addEventListener("click", (event) => {
                event.stopPropagation()
                send("leave", { toward: "after" })
            })
            body.appendChild(button)
        }
    }
    return end
}

async function open(config) {
    view?.destroy()
    view = undefined
    pendingPlace = undefined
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
        if (config.after) ends.after = afterEnd = endElement(config.after.label, config.after.title, "after")
        showComments()
        if (config.before) ends.before = endElement(config.before.label, config.before.title, "before")
        setPageColors(config.background, config.preferences?.theme)
        // Coming back from the next chapter opens at the end; a book finished
        // before starts over, since its last page is no place to pick it up.
        const order = book.readingOrder
        const last = order[order.length - 1]
        const start = config.atEnd && last
            ? { href: last.href, type: last.type, locations: { progression: 1 } }
            : (config.start?.locations?.totalProgression ?? 0) >= 1 ? null : config.start ?? null
        const place = pendingPlace === undefined ? start : pendingPlace
        pendingPlace = undefined
        view = new BookView(element, book, {
            location: (place) => send("location", {
                locator: place.locator,
                turned: place.turned,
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
    const body = afterEnd.querySelector(".chek-end-body")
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
        body.appendChild(button)
    }
    button.replaceChildren(icon(icons.chat), document.createTextNode(commentsLabel))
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
    goToProgression: (total) => {
        if (view) return view.goToProgression(total)
        if (total === 0) pendingPlace = null
    },
    chapterAt: (total) => send("chapterAt", { total, title: view?.chapterAt(total)?.title ?? null }),
    setPreferences: (preferences, background) => {
        setPageColors(background, preferences?.theme)
        return view?.setPreferences(preferences)
    },
}

send("ready")
