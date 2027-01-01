import { type Accessor, createMemo } from "solid-js"
import { type Account, accountByKey } from "../accounts.ts"
import { type Library, libraries } from "../client.ts"

/** The libraries this account may read. The server lists every library, so a reader's are picked out by their grants. */
export async function readableLibraries(account: Account): Promise<Library[]> {
  const all = (await libraries(account)).items
  if (account.user.role === "admin") return all
  return all.filter((library) => account.user.libraryIds.includes(library.id))
}

/** The account a screen's address names, when it's signed in. `SignedOut` is for when it isn't. */
export function createRouteAccount(key: () => string): Accessor<Account | undefined> {
  return createMemo(() => {
    const account = accountByKey(key())
    return account?.expired ? undefined : account
  })
}
