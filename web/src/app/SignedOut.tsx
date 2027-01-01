import { For, type JSX } from "solid-js"
import { Link } from "@tanstack/solid-router"
import { Failure } from "../components/Notice.tsx"
import { AlertCircle } from "../components/icons.tsx"
import { Alert } from "../components/ui/alert.tsx"
import { buttonVariants } from "../components/ui/button.tsx"
import { accountByKey, accounts, host } from "./accounts.ts"

declare module "@tanstack/solid-router" {
  interface HistoryState {
    /** Whether signing in was asked for by the screen before, to go back to after. */
    signInFrom?: boolean
  }
}

/** Leads to signing in to `server`, its address or an account's key, and back here once that's done. */
export function SignInLink(props: {
  server: string
  class?: string | undefined
  children: JSX.Element
}) {
  return (
    <Link
      to="/sign-in"
      search={{ server: props.server }}
      state={{ signInFrom: true }}
      class={props.class}
    >
      {props.children}
    </Link>
  )
}

/** On a screen that gathers from every server: those it leaves out because you were signed out of them. */
export function SignedOutServers() {
  return (
    <For each={accounts().filter((account) => account.expired)}>
      {(account) => (
        <Alert variant="destructive" class="mb-8">
          <AlertCircle />
          <p>
            You were signed out of {host(account.server)}.{" "}
            <SignInLink
              server={account.server}
              class={buttonVariants({ variant: "link", size: "inline" })}
            >
              Sign in again
            </SignInLink>
          </p>
        </Alert>
      )}
    </For>
  )
}

/** What a screen shows when its address names a server without an account to use: never added, or signed out. */
export function SignedOut(props: { server: string }) {
  return (
    <div class="grid gap-4">
      <Failure
        error={
          accountByKey(props.server)
            ? `You were signed out of ${props.server}.`
            : `You're not signed in to ${props.server}.`
        }
      />
      <SignInLink server={props.server} class={buttonVariants({ class: "justify-self-start" })}>
        Sign in
      </SignInLink>
    </div>
  )
}
