import { Match, Show, Switch, createSignal, onMount } from "solid-js"
import { useNavigate, useParams, useRouter, useSearch } from "@tanstack/solid-router"
import {
  ApiError,
  type Session,
  bundled,
  demo,
  demoServer,
  openLink,
  serverAddress,
  signIn,
  signInToDemo,
} from "../api.ts"
import { Page } from "../components/Page.tsx"
import { AlertCircle, Spinner } from "../components/icons.tsx"
import { Alert } from "../components/ui/alert.tsx"
import { Button, buttonVariants } from "../components/ui/button.tsx"
import { TextField, TextFieldInput, TextFieldLabel } from "../components/ui/text-field.tsx"
import { serverInfo } from "../admin/api.ts"
import { createResource } from "../lib/resource.ts"
import { account, accountByKey, addAccount, host } from "./accounts.ts"
import { Screen } from "./AppShell.tsx"

function message(error: unknown): string {
  return error instanceof Error ? error.message : "Something went wrong. Try again."
}

/** Fails after `ms`, for racing against a request that may never answer. */
export function late<T>(ms: number): Promise<T> {
  return new Promise((_, reject) => setTimeout(() => reject(new Error("Timed out.")), ms))
}

/** The first screen, before any server is signed in. */
export function Welcome() {
  // A server nobody has claimed yet has no account to sign in with, so its
  // own app sends the first visitor to set it up instead of asking for a
  // name and password that can't exist.
  const [info] = createResource(
    () => bundled,
    // A server that doesn't answer in time gets the sign-in form rather
    // than a spinner that never ends.
    () => Promise.race([serverInfo(location.origin), late<undefined>(8000)]),
  )
  return (
    <Switch>
      <Match when={bundled && info.loading}>
        <Page title="Welcome to Chek">
          <p role="status" class="flex items-center gap-2.5 text-muted-foreground">
            <Spinner class="size-[18px] text-link" />
            Connecting…
          </p>
        </Page>
      </Match>
      <Match when={!info.error && info()?.setupRequired}>
        <Page
          title="Welcome to Chek"
          lead="This server is new. Set it up to start reading: make your account, then point Chek at your books and comics."
        >
          <a href={`${import.meta.env.BASE_URL}admin`} class={buttonVariants({ class: "px-8" })}>
            Set up this server
          </a>
        </Page>
      </Match>
      <Match when={true}>
        <Page
          title="Welcome to Chek"
          lead={
            demo
              ? "This is the Chek demo, with a library of free books and comics to look around."
              : bundled
                ? "Sign in to read this server's books and comics."
                : "Sign in to your Chek server to read its books and comics in this browser."
          }
        >
          <SignInForm />
        </Page>
      </Match>
    </Switch>
  )
}

/** Signs in to one more server, from Settings. */
export function AddServer() {
  return (
    <Screen title="Add a server" narrow>
      <SignInForm />
    </Screen>
  )
}

function SignInForm() {
  const search = useSearch({ strict: false }) as () => { server?: string }
  const params = useParams({ strict: false }) as () => { server?: string }
  const navigate = useNavigate()
  const router = useRouter()
  const [error, setError] = createSignal("")
  const [busy, setBusy] = createSignal(false)

  // Back to what was being opened: the screen that asked for the sign-in,
  // or the one this form stands in for while there's no account.
  const finish = () => {
    const { server } = params()
    if (history.state?.signInFrom) {
      router.history.back()
    } else if (location.pathname === "/sign-in" || (server && !accountByKey(server))) {
      void navigate({ to: "/" })
    }
  }

  const run = async (signingIn: () => Promise<Session>) => {
    setBusy(true)
    setError("")
    try {
      addAccount(await signingIn())
      finish()
    } catch (failure) {
      setError(message(failure))
    } finally {
      setBusy(false)
    }
  }

  // A sign-in link that's waiting for a yes. Anyone can write a link that
  // names any server, so nothing is asked of that server, and no account
  // is added, until the person has seen its address and chosen to.
  const [link, setLink] = createSignal<{ server: string; code: string }>()

  onMount(() => {
    // The iOS app's link carries a one-time code in the fragment. It's
    // taken out of the address at once, so it isn't left in history.
    const code = new URLSearchParams(location.hash.slice(1)).get("code")
    const server = search().server
    // The demo has no other server to sign in to.
    if (!code || !server || demo) return
    history.replaceState(history.state, "", location.pathname + location.search)
    try {
      setLink({ server: serverAddress(server), code })
    } catch (failure) {
      setError(message(failure))
    }
  })

  const addLinked = async (linked: { server: string; code: string }) => {
    await run(async () => {
      try {
        return await openLink(linked.server, linked.code)
      } catch (failure) {
        throw failure instanceof ApiError && failure.status === 400
          ? new Error("This link has expired or was already used. Sign in below instead.")
          : failure
      }
    })
    // The code works once, so a link that failed gives way to the form.
    setLink(undefined)
  }

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    const form = new FormData(event.currentTarget as HTMLFormElement)
    void run(() =>
      signIn(
        bundled ? location.origin : serverAddress(String(form.get("server"))),
        String(form.get("name")).trim(),
        String(form.get("password")),
      ),
    )
  }

  // The demo has no other server to sign in to.
  if (demo) {
    return (
      <div class="grid gap-4">
        <Show when={error()}>
          <Alert variant="destructive">
            <AlertCircle />
            <p>{error()}</p>
          </Alert>
        </Show>
        <Button
          class="w-full sm:w-auto sm:justify-self-start sm:px-8"
          disabled={busy()}
          onClick={() => void run(signInToDemo)}
        >
          Open the demo
        </Button>
      </div>
    )
  }

  return (
    <Show when={link()} fallback={form()}>
      {(linked) => (
        <section class="grid gap-4" aria-labelledby="add-linked-server">
          <h2
            id="add-linked-server"
            class="text-[22px] leading-tight tracking-[-0.03em] [overflow-wrap:anywhere]"
          >
            Add {host(linked().server)}?
          </h2>
          <p class="text-[15px] leading-relaxed text-muted-foreground">
            The link you opened signs you in to the Chek server at{" "}
            <strong class="font-semibold text-foreground [overflow-wrap:anywhere]">
              {host(linked().server)}
            </strong>
            . Its books and comics show beside yours, and it sees what you search for. Add it only
            if you know this address.
          </p>
          <Show when={account(linked().server)}>
            <p class="text-[15px] leading-relaxed text-muted-foreground">
              You're already signed in to this server. Adding it again replaces that sign-in.
            </p>
          </Show>
          <div class="mt-2 flex flex-col gap-3 sm:flex-row">
            <Button class="sm:px-8" disabled={busy()} onClick={() => void addLinked(linked())}>
              <Show when={busy()}>
                <Spinner />
              </Show>
              Add server
            </Button>
            <Button variant="outline" disabled={busy()} onClick={() => setLink(undefined)}>
              Cancel
            </Button>
          </div>
        </section>
      )}
    </Show>
  )

  function form() {
    return (
      <div class="grid gap-8">
        <form class="grid gap-4" onSubmit={submit}>
          <Show when={!bundled}>
            <TextField
              name="server"
              defaultValue={search().server ?? params().server ?? ""}
              required
            >
              <TextFieldLabel>Server address</TextFieldLabel>
              <TextFieldInput
                placeholder="chek.example.com"
                autocomplete="url"
                inputmode="url"
                autocapitalize="off"
                spellcheck={false}
              />
            </TextField>
          </Show>
          <TextField name="name" required>
            <TextFieldLabel>Name</TextFieldLabel>
            <TextFieldInput autocomplete="username" autocapitalize="off" />
          </TextField>
          <TextField name="password" required>
            <TextFieldLabel>Password</TextFieldLabel>
            <TextFieldInput type="password" autocomplete="current-password" />
          </TextField>
          <Show when={error()}>
            <Alert variant="destructive">
              <AlertCircle />
              <p>{error()}</p>
            </Alert>
          </Show>
          <Button
            type="submit"
            class="mt-2 w-full sm:w-auto sm:justify-self-start sm:px-8"
            disabled={busy()}
          >
            <Show when={busy()}>
              <Spinner />
            </Show>
            Sign in
          </Button>
          <p class="text-sm text-muted-foreground">
            If you sign in to Chek with another service, set a password in the Chek app first.
          </p>
        </form>
        <Show when={!bundled}>
          <NewToChek />
        </Show>
      </div>
    )
  }
}

/**
 * For someone who landed here without a server: what Chek is, and the
 * three ways in that don't need one yet.
 */
function NewToChek() {
  const link = buttonVariants({ variant: "link", size: "inline" })
  return (
    <section class="grid gap-3 border-t pt-6 text-[15px] leading-relaxed text-muted-foreground">
      <h2 class="text-sm font-semibold text-foreground">New to Chek?</h2>
      <p>
        Chek is a free, open-source reader for books and comics. A Chek server is a library you run
        yourself, at home or anywhere, and this page reads from it.
      </p>
      <ul class="grid gap-2">
        <li>
          <a href={demoServer} class={link}>
            Try the demo
          </a>{" "}
          to look around a library of free books and comics. Nothing to install.
        </li>
        <li>
          <a href="https://docs.chek.page/get-started/quick-start/" class={link}>
            Run your own server
          </a>{" "}
          with one Docker command, in about ten minutes.
        </li>
        <li>
          <a href="https://chek.page" class={link}>
            Get the app
          </a>{" "}
          to read your own files on a phone or tablet, with no server or account.
        </li>
      </ul>
    </section>
  )
}
