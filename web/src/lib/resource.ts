import {
  type Resource,
  type Signal,
  createResource as createSolidResource,
  createSignal,
} from "solid-js"

/**
 * Solid's createResource, except reading it never suspends: it's
 * undefined until the first answer, then the latest one, kept while a
 * new one loads. After a failed load it's undefined again, where Solid's
 * throws and takes the whole screen down with it: show `.error` where the
 * answer would have been. `latest` is then the last answer that loaded, or
 * undefined if none did, so a screen can keep showing what it had.
 *
 * The router opens each screen in a transition under a Suspense boundary,
 * so with Solid's own resources a screen stayed hidden, and the last one
 * stayed up, until every request on it had answered. With these, a screen
 * opens at once and shows its own placeholders while it loads.
 */
export const createResource = ((...args: Parameters<typeof createSolidResource>) => {
  // Solid takes (fetcher, options?) or (source, fetcher, options?).
  const count = (args as unknown[]).length
  const at = count === 1 || (count === 2 && typeof args[1] !== "function") ? 1 : 2
  const options = (args[at] ?? {}) as { storage?: (init: unknown) => Signal<unknown> }
  // Solid's own `latest` throws after a failure, so hold the value signal
  // to read the last good answer. Solid only sets it when a load succeeds.
  let stored: Signal<unknown> | undefined
  const storage = options.storage ?? ((init: unknown) => createSignal(init))
  args[at] = {
    ...options,
    storage: (init: unknown) => (stored = storage(init)),
  } as never
  const [resource, actions] = createSolidResource(...args)
  const read = () => {
    const state = resource.state
    return state === "ready" || state === "refreshing" ? resource.latest : undefined
  }
  const latest = () => (resource.state === "errored" ? stored?.[0]() : read())
  Object.defineProperties(read, {
    state: { get: () => resource.state },
    error: { get: () => resource.error },
    loading: { get: () => resource.loading },
    latest: { get: latest },
  })
  return [read as Resource<unknown>, actions]
}) as typeof createSolidResource
