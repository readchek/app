import { createSignal, untrack } from "solid-js"
import type { Account } from "./accounts.ts"
import type { Progress } from "./client.ts"

// The newest place each server has told this tab of for each publication,
// whichever request said it. Lists load once and are kept for coming back
// to, so without this a series would still show a book as it was before it
// was read.

const [places, setPlaces] = createSignal(new Map<string, Progress>(), { equals: false })

const keyOf = (account: Account, id: number) => `${account.server}\n${account.user.id}\n${id}`

/** Notes a place the server answered with, unless a later one is known. */
export function notePlace(account: Account, id: number, place: Progress) {
  const key = keyOf(account, id)
  const all = untrack(places)
  const known = all.get(key)
  if (known && known.revision >= place.revision) return
  setPlaces(all.set(key, place))
}

/** The newest place known for a publication; undefined until the server has said. */
export function placeOf(account: Account, id: number): Progress | undefined {
  return places().get(keyOf(account, id))
}
