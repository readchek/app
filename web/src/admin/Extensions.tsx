import { For, Match, Show, Switch, createSignal, onMount } from "solid-js"
import { BusyButton } from "../components/BusyButton.tsx"
import { Failure, StatusNotice } from "../components/Notice.tsx"
import { createResource } from "../lib/resource.ts"
import { createTask } from "../lib/task.ts"
import { ApiError } from "../api.ts"
import { Lock } from "../components/icons.tsx"
import { Button } from "../components/ui/button.tsx"
import { Dialog, DialogContent } from "../components/ui/dialog.tsx"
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
import {
  Switch as Toggle,
  SwitchControl as ToggleControl,
  SwitchDescription as ToggleDescription,
  SwitchLabel as ToggleLabel,
  SwitchThumb as ToggleThumb,
} from "../components/ui/switch.tsx"
import { Heading, adminSession } from "./AdminShell.tsx"
import {
  type Credentials,
  type Repository,
  type Settings as ServerSettings,
  addRepository,
  deleteRepository,
  refreshRepository,
  repositories,
  settings,
  updateSettings,
} from "./api.ts"
import { Section, LoadingRows, ConfirmRemoval } from "./parts.tsx"
import { ago, call, count } from "./util.ts"

type CredentialKind = "none" | "bearer" | "basic" | "header"

// What a private repository's answer says to ask for.
const asked: Record<string, CredentialKind> = {
  repository_needs_token: "bearer",
  repository_needs_password: "basic",
  repository_needs_credentials: "header",
}

export function Extensions() {
  const session = adminSession()
  const [list, { mutate, refetch }] = createResource(() => call(repositories(session)))
  const [policy, { mutate: setPolicy }] = createResource(() => call(settings(session)))
  const [removing, setRemoving] = createSignal<Repository>()

  const change = async (changes: Partial<ServerSettings>) => {
    setPolicy(await call(updateSettings(session, changes)))
    // Whether people's own repositories are usable follows the switch.
    if (changes.allowAnyRepository !== undefined) void refetch()
  }

  const shared = () => list()?.filter((r) => r.allowListed) ?? []

  return (
    <>
      <Heading
        title="Extensions"
        lead="Repositories of sources people can browse and follow series from."
      />
      <div class="grid gap-10">
        <Switch>
          <Match when={list.error}>
            <Failure error={list.error} retry={() => void refetch()} />
          </Match>
          <Match when={list()}>
            <Show
              when={shared().length > 0}
              fallback={
                <p class="border-y py-6 text-[15px] leading-relaxed text-muted-foreground">
                  No repositories. Add the official one, chek.page/extensions, or one of your own.
                </p>
              }
            >
              <ul class="divide-y border-y">
                <For each={shared()}>
                  {(repository) => (
                    <RepositoryRow
                      repository={repository}
                      onRefreshed={(fresh) =>
                        mutate((items) => items?.map((r) => (r.id === fresh.id ? fresh : r)))
                      }
                      onRemove={() => setRemoving(repository)}
                    />
                  )}
                </For>
              </ul>
            </Show>
          </Match>
          <Match when={true}>
            <LoadingRows rows={2} widths={["w-40", "w-64"]} />
          </Match>
        </Switch>

        <AddRepository onAdded={(added) => mutate((items) => [...(items ?? []), added])} />

        <Section title="People's own repositories">
          <Show when={!policy.error} fallback={<Failure error={policy.error} />}>
            <PolicyToggle
              label="Let people add any repository"
              detail="Readers can add repositories only they see. Turning this off keeps them, but nothing from them is installed or run."
              checked={policy()?.allowAnyRepository}
              onChange={(allowAnyRepository) => change({ allowAnyRepository })}
            />
          </Show>
        </Section>

        {/* Servers before readers' comments don't have the setting. */}
        <Show when={policy()?.extensionComments !== undefined}>
          <Section title="Readers' comments">
            <PolicyToggle
              label="Show comments from sites"
              detail="Extensions from the repositories above can show the comments a site has under each chapter, read-only. Extensions from people's own repositories never do. Readers can still turn comments off for themselves."
              checked={policy()?.extensionComments}
              onChange={(extensionComments) => change({ extensionComments })}
            />
          </Section>
        </Show>
      </div>

      <Dialog open={removing() !== undefined} onOpenChange={(open) => !open && setRemoving()}>
        <DialogContent>
          <Show when={removing()}>
            {(repository) => (
              <RemoveRepository
                repository={repository()}
                onRemoved={() => {
                  mutate((items) => items?.filter((r) => r.id !== repository().id))
                  setRemoving()
                }}
                onCancel={() => setRemoving()}
              />
            )}
          </Show>
        </DialogContent>
      </Dialog>
    </>
  )
}

/** One of the server's settings as a switch, off and still until its value is known. */
function PolicyToggle(props: {
  label: string
  detail: string
  checked: boolean | undefined
  onChange: (on: boolean) => Promise<void>
}) {
  const { status, run } = createTask()
  return (
    <>
      <div class="border-y">
        <Toggle
          class="flex items-start justify-between gap-4 py-4 data-[disabled]:cursor-default [&:not([data-disabled])]:cursor-pointer"
          checked={props.checked ?? false}
          disabled={props.checked === undefined}
          onChange={(on) => void run(() => props.onChange(on))}
        >
          <span class="grid min-w-0 gap-0.5">
            <ToggleLabel>{props.label}</ToggleLabel>
            <ToggleDescription>{props.detail}</ToggleDescription>
          </span>
          <ToggleControl class="mt-0.5">
            <ToggleThumb />
          </ToggleControl>
        </Toggle>
      </div>
      <StatusNotice status={status()} />
    </>
  )
}

// A row is made again when its repository is replaced by a fresh answer, so
// what was checked on sight is remembered outside it and checked once.
const checkedOnSight = new Set<number>()

function RepositoryRow(props: {
  repository: Repository
  onRefreshed: (fresh: Repository) => void
  onRemove: () => void
}) {
  const session = adminSession()
  const { busy, status, run } = createTask()

  const refresh = () =>
    run(async () => props.onRefreshed(await call(refreshRepository(session, props.repository.id))))

  // A repository that was never read, such as the one a new server starts
  // with on servers before 0.6.1, would say "0 extensions" until someone
  // thought to check it.
  const unread = () => !props.repository.fetchedAt && !props.repository.fetchError
  onMount(() => {
    if (!unread() || checkedOnSight.has(props.repository.id)) return
    checkedOnSight.add(props.repository.id)
    void refresh()
  })

  const host = () => {
    const url = new URL(props.repository.url)
    return url.host + url.pathname.replace(/\/index\.json$/, "")
  }

  return (
    <li class="grid gap-3 py-4">
      <div class="flex flex-wrap items-start gap-x-4 gap-y-3">
        <div class="grid min-w-0 flex-1 gap-0.5">
          <span class="flex items-center gap-2 font-semibold">
            <span class="truncate">{props.repository.name ?? host()}</span>
            <Show when={props.repository.hasCredentials}>
              <span class="text-muted-foreground [&>svg]:size-3.5" title="Private">
                <Lock />
              </span>
            </Show>
          </span>
          <span class="truncate text-[15px] text-muted-foreground" dir="ltr">
            {host()}
          </span>
          <span class="text-sm text-muted-foreground">
            {unread()
              ? busy()
                ? "Checking for extensions…"
                : "Not checked yet"
              : count(props.repository.extensionCount, "extension", "extensions")}
            <Show when={props.repository.fetchedAt}>
              {(fetched) => <> · checked {ago(fetched())}</>}
            </Show>
          </span>
        </div>
        <div class="flex gap-2">
          <BusyButton variant="outline" size="sm" onClick={() => void refresh()} busy={busy()}>
            Check now<span class="sr-only">, {props.repository.name ?? host()}</span>
          </BusyButton>
          <Button variant="ghost" size="sm" class="text-destructive" onClick={props.onRemove}>
            Remove<span class="sr-only"> {props.repository.name ?? host()}</span>
          </Button>
        </div>
      </div>
      <Show when={status() || props.repository.fetchError}>
        <Failure
          error={
            status()?.text ||
            `The last check failed, so Chek keeps the extensions it found before: ${props.repository.fetchError}`
          }
        />
      </Show>
    </li>
  )
}

function AddRepository(props: { onAdded: (added: Repository) => void }) {
  const session = adminSession()
  const [kind, setKind] = createSignal<CredentialKind>("none")
  const { busy, status, setStatus, run } = createTask()

  const credentials = (form: FormData): Credentials | undefined => {
    const field = (key: string) => String(form.get(key) ?? "").trim()
    switch (kind()) {
      case "none":
        return undefined
      case "bearer":
        return { type: "bearer", token: field("token") }
      case "basic":
        return { type: "basic", username: field("username"), password: String(form.get("secret")) }
      case "header":
        return { type: "header", name: field("header"), value: field("value") }
    }
  }

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    const element = event.currentTarget as HTMLFormElement
    const form = new FormData(element)
    void run(async () => {
      const added = await call(
        addRepository(session, String(form.get("url")).trim(), credentials(form)),
      ).catch((failure) => {
        // A private repository says what it needs, so the form asks for it.
        const needed = failure instanceof ApiError && failure.code ? asked[failure.code] : undefined
        if (needed && kind() === "none") setKind(needed)
        throw failure
      })
      props.onAdded(added)
      element.reset()
      setKind("none")
      setStatus({
        text: `Added ${added.name ?? "the repository"}, with ${count(added.extensionCount, "extension", "extensions")}.`,
        ok: true,
      })
    })
  }

  return (
    <Section title="Add a repository">
      <form class="grid gap-4" onSubmit={submit}>
        <TextField name="url" required>
          <TextFieldLabel>Address</TextFieldLabel>
          <TextFieldInput
            placeholder="chek.page/extensions or github:owner/repo"
            autocapitalize="off"
            spellcheck={false}
            dir="ltr"
          />
          <TextFieldDescription>
            Its index.json, the folder holding it, or a GitHub repository.
          </TextFieldDescription>
        </TextField>
        <RadioGroup value={kind()} onChange={(value) => setKind(value as CredentialKind)}>
          <RadioGroupLabel class="mb-1">Signing in</RadioGroupLabel>
          <div class="divide-y border-y">
            <RadioGroupItem value="none">
              <RadioGroupItemLabel>Public</RadioGroupItemLabel>
              <RadioGroupItemDescription>Anyone can read it.</RadioGroupItemDescription>
            </RadioGroupItem>
            <RadioGroupItem value="bearer">
              <RadioGroupItemLabel>Access token</RadioGroupItemLabel>
              <RadioGroupItemDescription>
                Such as a read-only GitHub token for a private repository.
              </RadioGroupItemDescription>
            </RadioGroupItem>
            <RadioGroupItem value="basic">
              <RadioGroupItemLabel>Username and password</RadioGroupItemLabel>
              <RadioGroupItemDescription>HTTP Basic.</RadioGroupItemDescription>
            </RadioGroupItem>
            <RadioGroupItem value="header">
              <RadioGroupItemLabel>A header</RadioGroupItemLabel>
              <RadioGroupItemDescription>Such as an API key.</RadioGroupItemDescription>
            </RadioGroupItem>
          </div>
        </RadioGroup>
        <Switch>
          <Match when={kind() === "bearer"}>
            <TextField name="token" required>
              <TextFieldLabel>Token</TextFieldLabel>
              <TextFieldInput type="password" autocomplete="off" />
            </TextField>
          </Match>
          <Match when={kind() === "basic"}>
            <TextField name="username" required>
              <TextFieldLabel>Username</TextFieldLabel>
              <TextFieldInput autocomplete="off" autocapitalize="off" />
            </TextField>
            <TextField name="secret" required>
              <TextFieldLabel>Password</TextFieldLabel>
              <TextFieldInput type="password" autocomplete="off" />
            </TextField>
          </Match>
          <Match when={kind() === "header"}>
            <TextField name="header" required>
              <TextFieldLabel>Header name</TextFieldLabel>
              <TextFieldInput placeholder="X-Api-Key" autocomplete="off" />
            </TextField>
            <TextField name="value" required>
              <TextFieldLabel>Value</TextFieldLabel>
              <TextFieldInput type="password" autocomplete="off" />
            </TextField>
          </Match>
        </Switch>
        <Show when={kind() !== "none"}>
          <p class="text-sm text-muted-foreground">
            Sent only to the repository's own address, and never shown again.
          </p>
        </Show>
        <StatusNotice status={status()} role="status" />
        <BusyButton
          type="submit"
          class="mt-2 w-full sm:w-auto sm:justify-self-start sm:px-8"
          busy={busy()}
        >
          Add repository
        </BusyButton>
      </form>
    </Section>
  )
}

function RemoveRepository(props: {
  repository: Repository
  onRemoved: () => void
  onCancel: () => void
}) {
  const session = adminSession()
  const { busy, status, run } = createTask()

  const remove = () =>
    run(async () => {
      await call(deleteRepository(session, props.repository.id))
      props.onRemoved()
    })

  return (
    <ConfirmRemoval
      title={`Remove ${props.repository.name ?? "this repository"}?`}
      detail="Everyone's extensions from it are uninstalled, and libraries that follow series through them stop syncing until they're installed again."
      action="Remove repository"
      busy={busy()}
      disabled={busy()}
      status={status()}
      onConfirm={() => void remove()}
      onCancel={props.onCancel}
    />
  )
}
