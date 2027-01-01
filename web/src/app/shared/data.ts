import { type Accessor, createMemo } from "solid-js"
import { type Account, accountByKey } from "../accounts.ts"
import { type Library, libraries } from "../client.ts"

/** The libraries this account may read. The server lists every library, so a reader's are picked out by their grants. */
export async function readableLibraries(account: Account): Promise<Library[]> {
  const all = (await libraries(account)).items
  if (account.user.role === "admin") return all
  return all.filter((library) => account.user.libraryIds.includes(library.id))
}

/** Why a screen's address has no account to use: it was never added, or its session ended. */
export function accountProblem(key: string): Error {
  return new Error(
    accountByKey(key)?.expired
      ? "You were signed out of this server. Sign in again in Settings."
      : "You're not signed in to this server. Add it in Settings.",
  )
}

/** The account a screen's address names, when it's signed in. See `accountProblem` for when it isn't. */
export function createRouteAccount(key: () => string): Accessor<Account | undefined> {
  return createMemo(() => {
    const account = accountByKey(key())
    return account?.expired ? undefined : account
  })
}
