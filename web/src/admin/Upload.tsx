import { For, Show, createSignal, onCleanup } from "solid-js"
import { createStore } from "solid-js/store"
import { Spinner } from "../components/icons.tsx"
import { Button } from "../components/ui/button.tsx"
import {
  TextField,
  TextFieldDescription,
  TextFieldInput,
  TextFieldLabel,
} from "../components/ui/text-field.tsx"
import { ApiError } from "../api.ts"
import { message } from "../lib/message.ts"
import { adminSession } from "./AdminShell.tsx"
import { type Uploaded, uploadFile } from "./api.ts"
import { call, count } from "./util.ts"
import { isBook, uploadPath } from "./words.ts"

type Item = {
  path: string
  file: File
  state: "waiting" | "sending" | "failed" | Uploaded
  /** How much has gone, from 0 to 1. */
  sent: number
  error?: string
}

const said: Record<Uploaded, string> = {
  added: "Added",
  there: "Already here",
  queued: "Added. Shows up when the scan ends",
}

/** Sends books from this device into a folder library, one at a time. */
export function Upload(props: { libraryId: number; onAdded: () => void }) {
  const session = adminSession()
  const [folder, setFolder] = createSignal("")
  const [items, setItems] = createStore<Item[]>([])
  const [skipped, setSkipped] = createSignal(0)
  const [busy, setBusy] = createSignal(false)
  const leaving = new AbortController()
  let files: HTMLInputElement | undefined
  let folders: HTMLInputElement | undefined

  // Leaving the screen stops the upload, so the browser asks first when the
  // whole page would go.
  const ask = (event: BeforeUnloadEvent) => {
    if (busy()) event.preventDefault()
  }
  addEventListener("beforeunload", ask)
  onCleanup(() => {
    removeEventListener("beforeunload", ask)
    leaving.abort()
  })

  const choose = (input: HTMLInputElement) => {
    const chosen = [...(input.files ?? [])]
    // So choosing the same file again is a change.
    input.value = ""
    const books = chosen.filter((file) => isBook(file.name))
    setSkipped(chosen.length - books.length)
    const added = books.map((file): Item => ({
      path: uploadPath(folder(), file),
      file,
      state: "waiting",
      sent: 0,
    }))
    // What's finished makes way for the new choice.
    setItems((before) => [
      ...before.filter((item) => item.state === "waiting" || item.state === "sending"),
      ...added,
    ])
    void send()
  }

  const send = async () => {
    if (busy()) return
    setBusy(true)
    for (;;) {
      const index = items.findIndex((item) => item.state === "waiting")
      if (index < 0 || leaving.signal.aborted) break
      const { path, file } = items[index]!
      // Found again each time, as choosing more files moves it.
      const set = (change: Partial<Item>) => setItems((item) => item.file === file, change)
      set({ state: "sending", sent: 0 })
      try {
        const state = await call(
          uploadFile(session, props.libraryId, path, file, (sent) => set({ sent }), leaving.signal),
        )
        set({ state })
        props.onAdded()
      } catch (failure) {
        if (leaving.signal.aborted) return
        set({ state: "failed", error: message(failure) })
        // Every other file would be refused the same way.
        if (failure instanceof ApiError && failure.code === "library_read_only") {
          setItems((item) => item.state === "waiting", {
            state: "failed",
            error: "Not sent.",
          })
        }
      }
    }
    setBusy(false)
  }

  const retry = () => {
    setItems((item) => item.state === "failed", { state: "waiting", error: undefined })
    void send()
  }

  const done = () => items.filter((item) => item.state in said).length
  const failed = () => items.filter((item) => item.state === "failed").length

  return (
    <div class="grid gap-4">
      <p class="text-[15px] leading-relaxed text-muted-foreground">
        Sends books and comics from this device to the library's folder. Nothing already there is
        replaced.
      </p>
      <TextField value={folder()} onChange={setFolder}>
        <TextFieldLabel>Folder in the library</TextFieldLabel>
        <TextFieldInput placeholder="Saga" autocomplete="off" />
        <TextFieldDescription>
          Optional. Files in one folder make a series, unless the files name theirs.
        </TextFieldDescription>
      </TextField>
      <input
        ref={(input) => (files = input)}
        type="file"
        multiple
        hidden
        onChange={(event) => choose(event.currentTarget)}
      />
      <input
        ref={(input) => {
          folders = input
          input.webkitdirectory = true
        }}
        type="file"
        multiple
        hidden
        onChange={(event) => choose(event.currentTarget)}
      />
      <div class="flex flex-wrap gap-3">
        <Button type="button" variant="outline" onClick={() => files?.click()}>
          Choose files
        </Button>
        <Button type="button" variant="outline" onClick={() => folders?.click()}>
          Choose a folder
        </Button>
      </div>
      <p role="status" class="text-[15px]" classList={{ "sr-only": !items.length && !skipped() }}>
        <Show when={items.length > 0}>
          {busy()
            ? `Sending ${done() + failed() + 1} of ${items.length}.`
            : `${count(done(), "file", "files")} sent${failed() ? `, ${failed()} not` : ""}.`}
        </Show>
        <Show when={skipped() > 0}>
          {" "}
          Left out {count(skipped(), "file", "files")} Chek can't read.
        </Show>
      </p>
      <Show when={items.length > 0}>
        <ul class="max-h-96 divide-y overflow-y-auto border-y" tabindex="0" aria-label="Uploads">
          <For each={items}>
            {(item) => (
              <li class="grid gap-0.5 py-3">
                <span class="flex items-center justify-between gap-4">
                  <span class="min-w-0 truncate text-[15px]" dir="auto">
                    {item.path}
                  </span>
                  <span class="flex shrink-0 items-center gap-2 text-sm text-muted-foreground tabular-nums">
                    <Show when={item.state === "sending"}>
                      <Spinner class="size-3.5" />
                      {/* All of it has gone, and the server is reading the book. */}
                      {item.sent < 1 ? `${Math.floor(item.sent * 100)}%` : "Reading"}
                    </Show>
                    <Show when={item.state === "waiting"}>Waiting</Show>
                    <Show when={item.state === "failed"}>Not added</Show>
                    <Show when={item.state in said}>{said[item.state as Uploaded]}</Show>
                  </span>
                </span>
                <Show when={item.error}>
                  <span class="text-sm text-destructive">{item.error}</span>
                </Show>
              </li>
            )}
          </For>
        </ul>
      </Show>
      <Show when={failed() > 0 && !busy()}>
        <Button variant="outline" size="sm" class="justify-self-start" onClick={retry}>
          Try again
        </Button>
      </Show>
    </div>
  )
}
