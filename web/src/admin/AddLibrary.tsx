import { Match, Show, Switch, createSignal } from "solid-js"
import { createResource } from "../lib/resource.ts"
import { Link, useNavigate, useSearch } from "@tanstack/solid-router"
import { AlertCircle, Spinner } from "../components/icons.tsx"
import { Alert } from "../components/ui/alert.tsx"
import { Button, buttonVariants } from "../components/ui/button.tsx"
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
import { call, message } from "./util.ts"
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
  const [error, setError] = createSignal("")
  const [busy, setBusy] = createSignal(false)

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

  const submit = async (event: SubmitEvent) => {
    event.preventDefault()
    setBusy(true)
    setError("")
    try {
      const added = await call(
        addLibrary(session, library(new FormData(event.currentTarget as HTMLFormElement))),
      )
      void navigate({
        to: "/admin/libraries/$libraryId",
        params: { libraryId: String(added.id) },
      })
    } catch (failure) {
      setError(
        kind() === "folder" ? folderError(message(failure), path().trim()) : message(failure),
      )
    } finally {
      setBusy(false)
    }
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
            setError("")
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

        <Show when={error()}>
          <Alert variant="destructive">
            <AlertCircle />
            <p>{error()}</p>
          </Alert>
        </Show>
        <div class="flex flex-col gap-3 sm:flex-row sm:items-center">
          <Button type="submit" class="w-full sm:w-auto sm:px-8" disabled={busy()}>
            <Show when={busy()}>
              <Spinner />
            </Show>
            {kind() === "folder" ? "Add library" : `Connect to ${source()}`}
          </Button>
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
