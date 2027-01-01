import { For, type JSX, Match, Show, Switch, createSignal } from "solid-js"
import { message } from "../../lib/message.ts"
import { BusyButton } from "../../components/BusyButton.tsx"
import { Failure, StatusNotice } from "../../components/Notice.tsx"
import { createResource } from "../../lib/resource.ts"
import { createTask } from "../../lib/task.ts"
import { useNavigate, useParams } from "@tanstack/solid-router"
import { Badge } from "../../components/ui/badge.tsx"
import { Button } from "../../components/ui/button.tsx"
import { TextField, TextFieldInput, TextFieldLabel } from "../../components/ui/text-field.tsx"
import { Skeleton } from "../../components/ui/skeleton.tsx"
import { ContentRatingsForm } from "../../routes/ContentSettings.tsx"
import { type Account, accountByKey, expire, host } from "../accounts.ts"
import { Breadcrumbs, Screen } from "../AppShell.tsx"
import {
  type DeviceSession,
  changePassword,
  endSession,
  identities,
  sessions,
  unlinkIdentity,
} from "./api.ts"
import { Connect } from "./Connect.tsx"
import { signOutOf } from "./Settings.tsx"

/** One server's account: which series sites show, where you're signed in, and your password. */
export function AccountSettings() {
  const params = useParams({ from: "/app/settings/$server" })
  const navigate = useNavigate()
  const account = () => accountByKey(params().server)
  const toSettings = () => void navigate({ to: "/settings" })

  return (
    <Screen
      title={account() ? host(account()!.server) : "Server"}
      lead={
        account() && (
          <>
            {account()!.user.name}
            {account()!.user.role === "admin" ? ", admin" : ""}
          </>
        )
      }
      back={<Breadcrumbs trail={[{ label: "Settings", to: { to: "/settings" } }]} />}
      narrow
    >
      <Switch>
        <Match when={!account()}>
          <Failure error="You're not signed in to this server. Add it in Settings." />
        </Match>
        <Match when={account()?.expired}>
          <Failure error="This server signed you out. Sign in again from Settings to change your account." />
        </Match>
        <Match when={account()} keyed>
          {(current) => (
            <div class="grid gap-12">
              <Section
                title="Content"
                detail="Which series sites show you when you browse and search them."
              >
                <ContentRatingsForm
                  session={current}
                  savedText="Saved. Sites show the change the next time you open one."
                  onUnauthorized={() => expire(current.server)}
                />
              </Section>
              <Show when={!current.user.demo}>
                <Connect account={current} />
              </Show>
              <Devices account={current} />
              <Show when={!current.user.demo}>
                <Password account={current} />
                <Identities account={current} />
              </Show>
              <div class="border-t pt-6">
                <Button
                  variant="outline"
                  class="text-destructive"
                  onClick={() => void signOutOf(current.server).then(toSettings)}
                >
                  Sign out of this server
                </Button>
              </div>
            </div>
          )}
        </Match>
      </Switch>
    </Screen>
  )
}

function Section(props: { title: string; detail?: string; children: JSX.Element }) {
  return (
    <section>
      <h2 class="mb-1 text-sm font-semibold">{props.title}</h2>
      <Show when={props.detail}>
        <p class="mb-3 text-[15px] text-muted-foreground">{props.detail}</p>
      </Show>
      {props.children}
    </section>
  )
}

const shortList = 5

const dates = new Intl.DateTimeFormat(undefined, { dateStyle: "medium" })

function lastUsed(session: DeviceSession): string {
  if (session.current) return "This browser"
  const days = (Date.now() - Date.parse(session.lastUsedAt)) / 86_400_000
  // Servers note use at most once an hour, so recent use reads as today.
  if (days < 1) return "Used today"
  return `Last used ${dates.format(new Date(session.lastUsedAt))}`
}

/** Every device signed in to the account, with a way to sign each other one out. */
function Devices(props: { account: Account }) {
  const [list, { refetch }] = createResource(() => sessions(props.account))
  const [ending, setEnding] = createSignal<number>()
  const [failure, setFailure] = createSignal<string>()
  const [all, setAll] = createSignal(false)
  const others = () => (list() ?? []).filter((session) => !session.current)
  // Sign-ins pile up, one per browser and app, so the list starts short.
  const shown = () => {
    const items = list() ?? []
    return all() ? items : items.slice(0, shortList)
  }

  const endOthers = async () => {
    setEnding(-1)
    setFailure(undefined)
    try {
      await Promise.all(others().map((session) => endSession(props.account, session.id)))
    } catch (error) {
      setFailure(message(error))
    } finally {
      await refetch()
      setEnding(undefined)
    }
  }

  const end = async (session: DeviceSession) => {
    setEnding(session.id)
    setFailure(undefined)
    try {
      await endSession(props.account, session.id)
      await refetch()
    } catch (error) {
      setFailure(message(error))
    } finally {
      setEnding(undefined)
    }
  }

  return (
    <Section
      title="Devices"
      detail={
        props.account.user.demo
          ? "The demo shows only this browser, since other visitors share its account."
          : "Where you're signed in. Sign out a device you no longer use or have lost."
      }
    >
      <Switch>
        <Match when={list.error}>
          <Failure error={list.error} />
        </Match>
        <Match when={list()}>
          <>
            <ul class="divide-y border-y">
              <For each={shown()}>
                {(session) => (
                  <li class="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 py-4">
                    <div class="min-w-0">
                      <p class="flex items-center gap-2 font-semibold">
                        <span class="truncate">{session.device ?? "Unnamed device"}</span>
                        <Show when={session.current}>
                          <Badge variant="butter">This browser</Badge>
                        </Show>
                      </p>
                      <p class="mt-0.5 text-[15px] text-muted-foreground">
                        {session.current
                          ? `Signed in ${dates.format(new Date(session.createdAt))}`
                          : lastUsed(session)}
                      </p>
                    </div>
                    <Show when={!session.current && !props.account.user.demo}>
                      <BusyButton
                        variant="ghost"
                        size="sm"
                        class="text-destructive"
                        disabled={ending() !== undefined}
                        onClick={() => void end(session)}
                        busy={ending() === session.id}
                      >
                        Sign out<span class="sr-only"> {session.device ?? "Unnamed device"}</span>
                      </BusyButton>
                    </Show>
                  </li>
                )}
              </For>
            </ul>
            <div class="mt-4 flex flex-wrap gap-2">
              <Show when={!all() && (list()?.length ?? 0) > shortList}>
                <Button variant="outline" size="sm" onClick={() => setAll(true)}>
                  Show all {list()?.length}
                </Button>
              </Show>
              <Show when={others().length > 1 && !props.account.user.demo}>
                <BusyButton
                  variant="outline"
                  size="sm"
                  class="text-destructive"
                  disabled={ending() !== undefined}
                  onClick={() => void endOthers()}
                  busy={ending() === -1}
                >
                  Sign out every other device
                </BusyButton>
              </Show>
            </div>
          </>
        </Match>
        <Match when={true}>
          <div class="grid gap-3 border-y py-4" aria-busy="true">
            <Skeleton class="h-5 w-48" />
            <Skeleton class="h-4 w-32" />
          </div>
        </Match>
      </Switch>
      <Show when={failure()}>
        <Failure class="mt-4" error={failure()} />
      </Show>
    </Section>
  )
}

/** Changing the password, which signs every other device out. */
function Password(props: { account: Account }) {
  const { busy, status, setStatus, run } = createTask()

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    const form = event.currentTarget as HTMLFormElement
    const data = new FormData(form)
    const current = String(data.get("current") ?? "")
    const next = String(data.get("new") ?? "")
    if (next !== String(data.get("confirm") ?? "")) {
      setStatus({ text: "The new passwords don't match.", ok: false })
      return
    }
    void run(async () => {
      await changePassword(props.account, current || undefined, next)
      form.reset()
      setStatus({
        text: "Your password is changed, and your other devices are signed out.",
        ok: true,
      })
    })
  }

  return (
    <Section title="Password" detail="Changing it signs out every other device.">
      <form class="grid gap-4" onSubmit={(event) => void submit(event)}>
        <TextField name="current">
          <TextFieldLabel>Current password</TextFieldLabel>
          <TextFieldInput type="password" autocomplete="current-password" />
        </TextField>
        <TextField name="new" required>
          <TextFieldLabel>New password</TextFieldLabel>
          <TextFieldInput type="password" autocomplete="new-password" minLength={8} />
        </TextField>
        <TextField name="confirm" required>
          <TextFieldLabel>New password again</TextFieldLabel>
          <TextFieldInput type="password" autocomplete="new-password" minLength={8} />
        </TextField>
        <p class="text-sm text-muted-foreground">
          At least 8 characters. If you've only signed in with another service, leave the current
          password empty.
        </p>
        <StatusNotice status={status()} />
        <BusyButton type="submit" class="w-full sm:w-auto sm:justify-self-start" busy={busy()}>
          Change password
        </BusyButton>
      </form>
    </Section>
  )
}

/** The services the account signs in with, when it has any. */
function Identities(props: { account: Account }) {
  const [list, { refetch }] = createResource(() => identities(props.account))
  const [failure, setFailure] = createSignal<string>()

  const unlink = async (provider: string) => {
    setFailure(undefined)
    try {
      await unlinkIdentity(props.account, provider)
      await refetch()
    } catch (error) {
      setFailure(message(error))
    }
  }

  return (
    <Show when={(list()?.length ?? 0) > 0}>
      <Section title="Sign-in services" detail="Services you can sign in to this server with.">
        <ul class="divide-y border-y">
          <For each={list()}>
            {(identity) => (
              <li class="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 py-4">
                <div class="min-w-0">
                  <p class="truncate font-semibold">{identity.provider}</p>
                  <p class="mt-0.5 truncate text-[15px] text-muted-foreground">{identity.name}</p>
                </div>
                <Button
                  variant="ghost"
                  size="sm"
                  class="text-destructive"
                  onClick={() => void unlink(identity.provider)}
                >
                  Unlink<span class="sr-only"> {identity.provider}</span>
                </Button>
              </li>
            )}
          </For>
        </ul>
        <Show when={failure()}>
          <Failure class="mt-4" error={failure()} />
        </Show>
      </Section>
    </Show>
  )
}
