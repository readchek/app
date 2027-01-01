import { createSignal } from "solid-js"
import { message } from "./message.ts"

/** What a form or button last did, for a `StatusNotice` to show. */
export type Status = { text: string; ok: boolean }

/**
 * What a screen's buttons ask the server for, one at a time. `run` clears
 * the last status, and sets one when the action fails. Screens with more
 * than one button name what's running, so the right one can show it.
 */
export function createTask<Name extends string = never>() {
  const [running, setRunning] = createSignal<Name | true>()
  const [status, setStatus] = createSignal<Status>()

  const run = async (action: () => Promise<unknown>, name?: Name) => {
    setRunning(() => name ?? true)
    setStatus(undefined)
    try {
      await action()
    } catch (failure) {
      setStatus({ text: message(failure), ok: false })
    } finally {
      setRunning(undefined)
    }
  }

  return {
    /** Whether anything is running, or the action named. */
    busy: (name?: Name) => (name ? running() === name : running() !== undefined),
    status,
    setStatus,
    run,
  }
}
