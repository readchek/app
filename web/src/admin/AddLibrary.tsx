import { Match, Show, Switch, createSignal } from "solid-js"
import { createResource } from "../lib/resource.ts"
import { Link, useNavigate, useSearch } from "@tanstack/solid-router"
import { message } from "../lib/message.ts"
import { createTask } from "../lib/task.ts"
import { BusyButton } from "../components/BusyButton.tsx"
import { StatusNotice } from "../components/Notice.tsx"
import { buttonVariants } from "../components/ui/button.tsx"
import { Checkbox, CheckboxLabel } from "../components/ui/checkbox.tsx"
import {
  TextField,
  TextFieldDescription,
  TextFieldInput,
  TextFieldLabel,
} from "../components/ui/text-field.tsx"
import {
  RadioGroup,
  RadioGroupItem,
  RadioGroupItemDescription,
  RadioGroupItemLabel,
  RadioGroupLabel,
} from "../components/ui/radio-group.tsx"
import { Heading, adminSession } from "./AdminShell.tsx"
import {
  FolderField,
  SourceFields,
  type SourceType,
  sourceName,
  sourceSettings,
} from "./SourceFields.tsx"
import { type NewLibrary, addLibrary, libraries } from "./api.ts"
import { call } from "./util.ts"
import { folderError, overlapping } from "./words.ts"

type Kind = "folder" | SourceType

export function AddLibrary() {
  const session = adminSession()
  const navigate = useNavigate()
  const search = useSearch({ from: "/admin/libraries/new" })
  const [kind, setKind] = createSignal<Kind>("folder")
  const [name, setName] = createSignal("")
  const [path, setPath] = createSignal("")
  const [writeProgress, setWriteProgress] = createSignal(true)
  const { busy, status, setStatus, run } = createTask()

  // Only for a note beside the folder, so a failure is left unsaid.
  const [existing] = createResource(() => call(libraries(session)).catch(() => []))

  const source = () => sourceName(kind() as SourceType)
  const shared = () => overlapping(existing() ?? [], path())

  const library = (form: FormData): NewLibrary => {
    const type = kind()
    return type === "folder"
      ? { name: name().trim(), path: path().trim() }
      : { name: name().trim(), ...sourceSettings(type, form, writeProgress()) }
  }

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    const asked = library(new FormData(event.currentTarget as HTMLFormElement))
    void run(async () => {
      const added = await call(addLibrary(session, asked)).catch((failure) => {
        throw kind() === "folder"
          ? new Error(folderError(message(failure), path().trim()))
          : failure
      })
      void navigate({
        to: "/admin/libraries/$libraryId",
        params: { libraryId: String(added.id) },
      })
    })
  }

  return (
    <>
      <Show when={search().welcome}>
        <p class="mb-3 text-sm font-semibold text-link">Step 2 of 2</p>
      </Show>
      <Heading
        title="Add a library"
        lead={
          search().welcome
            ? "You're the server's admin. Now point Chek at your books and comics."
            : "Chek scans it for books and comics, and keeps it up to date."
        }
      />
      <form class="grid gap-8" onSubmit={submit}>
        <RadioGroup
          value={kind()}
          disabled={busy()}
          onChange={(value) => {
            setKind(value as Kind)
            setStatus(undefined)
          }}
        >
          <RadioGroupLabel class="mb-1">Where your library is</RadioGroupLabel>
          <div class="divide-y border-y">
            <RadioGroupItem value="folder">
              <RadioGroupItemLabel>A folder on this server</RadioGroupItemLabel>
              <RadioGroupItemDescription>
                EPUB, PDF, CBZ, CBR and more, in folders the server can read.
              </RadioGroupItemDescription>
            </RadioGroupItem>
            <RadioGroupItem value="komga">
              <RadioGroupItemLabel>A Komga server</RadioGroupItemLabel>
              <RadioGroupItemDescription>
                Read what one Komga account sees. Komga keeps the files.
              </RadioGroupItemDescription>
            </RadioGroupItem>
            <RadioGroupItem value="kavita">
              <RadioGroupItemLabel>A Kavita server</RadioGroupItemLabel>
              <RadioGroupItemDescription>
                Read what one Kavita account sees. Kavita keeps the files.
              </RadioGroupItemDescription>
            </RadioGroupItem>
          </div>
        </RadioGroup>

        <div class="grid gap-4">
          <Switch>
            <Match when={kind() === "folder"}>
              <FolderField
                value={path()}
                onChange={setPath}
                onPick={(picked) => {
                  if (!name().trim()) setName(picked.split("/").filter(Boolean).pop() ?? "")
                }}
              />
              <Show when={shared()}>
                {(other) => (
                  <p role="status" class="text-sm leading-snug text-muted-foreground">
                    {other().name} already reads {other().path}. Books in both folders show up
                    twice, each with its own progress.
                  </p>
                )}
              </Show>
            </Match>
            <Match when={kind() !== "folder"}>
              <SourceFields type={kind() as SourceType} />
            </Match>
          </Switch>
          <TextField name="name" value={name()} onChange={setName} required>
            <TextFieldLabel>Name</TextFieldLabel>
            <TextFieldInput placeholder={kind() === "folder" ? "Comics" : source()} />
            <TextFieldDescription>What readers see this library called.</TextFieldDescription>
          </TextField>
          <Show when={kind() !== "folder"}>
            <Checkbox checked={writeProgress()} onChange={setWriteProgress} class="mt-2">
              <CheckboxLabel>
                Write my reading progress back to {source()}, so its own apps resume where Chek left
                off.
              </CheckboxLabel>
            </Checkbox>
          </Show>
        </div>

        <StatusNotice status={status()} />
        <div class="flex flex-col gap-3 sm:flex-row sm:items-center">
          <BusyButton type="submit" class="w-full sm:w-auto sm:px-8" busy={busy()}>
            {kind() === "folder" ? "Add library" : `Connect to ${source()}`}
          </BusyButton>
          <Link
            to="/admin/libraries"
            class={buttonVariants({ variant: "ghost", class: "w-full sm:w-auto" })}
          >
            {search().welcome ? "Skip for now" : "Cancel"}
          </Link>
        </div>
      </form>
    </>
  )
}
