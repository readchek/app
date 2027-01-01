import type { JSX } from "solid-js"
import { Link } from "@tanstack/solid-router"
import { AlertCircle } from "../components/icons.tsx"
import { Alert } from "../components/ui/alert.tsx"
import { buttonVariants } from "../components/ui/button.tsx"
import { accountByKey } from "./accounts.ts"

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

/** What a screen shows when its address names a server without an account to use: never added, or signed out. */
export function SignedOut(props: { server: string }) {
  return (
    <div class="grid gap-4">
      <Alert variant="destructive">
        <AlertCircle />
        <p>
          {accountByKey(props.server)
            ? `You were signed out of ${props.server}.`
            : `You're not signed in to ${props.server}.`}
        </p>
      </Alert>
      <SignInLink server={props.server} class={buttonVariants({ class: "justify-self-start" })}>
        Sign in
      </SignInLink>
    </div>
  )
}
