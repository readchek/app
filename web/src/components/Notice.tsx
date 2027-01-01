import { Show, createEffect, onCleanup } from "solid-js"
import { ApiError } from "../api.ts"
import { message } from "../lib/message.ts"
import type { Status } from "../lib/task.ts"
import { AlertCircle, CheckCircle } from "./icons.tsx"
import { Alert } from "./ui/alert.tsx"
import { Button } from "./ui/button.tsx"

/**
 * Why something didn't work: an error, or the words themselves. With `retry`
 * it offers to try again, unless the server said that can't help: it's gone,
 * or it needs a sign-in. When the server couldn't be reached, it tries by
 * itself as the connection comes back.
 */
export function Failure(props: {
  error: unknown
  /** What to say when the error has no words of its own. */
  otherwise?: string
  class?: string
  retry?: () => void
}) {
  const line = (
    <Alert variant="destructive" class={props.class}>
      <AlertCircle />
      <p>{typeof props.error === "string" ? props.error : message(props.error, props.otherwise)}</p>
    </Alert>
  )
  const canHelp = () =>
    !(props.error instanceof ApiError && [401, 403, 404].includes(props.error.status))
  createEffect(() => {
    const { retry, error } = props
    if (!retry || !(error instanceof ApiError) || error.status !== 0) return
    const again = () => retry()
    addEventListener("online", again)
    onCleanup(() => removeEventListener("online", again))
  })
  return (
    <Show when={props.retry} fallback={line}>
      <div class="grid gap-4">
        {line}
        <Show when={canHelp()}>
          <Button variant="outline" class="justify-self-start" onClick={() => props.retry!()}>
            Try again
          </Button>
        </Show>
      </div>
    </Show>
  )
}

/** How what was asked for went, once there's something to say. */
export function StatusNotice(props: { status: Status | undefined; role?: "status" }) {
  return (
    <Show when={props.status}>
      {(shown) => (
        <Alert
          variant={shown().ok ? "success" : "destructive"}
          role={props.role ?? (shown().ok ? "status" : "alert")}
        >
          {shown().ok ? <CheckCircle /> : <AlertCircle />}
          <p>{shown().text}</p>
        </Alert>
      )}
    </Show>
  )
}
