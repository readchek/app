import { ApiError } from "../../api.ts"
import type { Locator } from "../client.ts"

/** Whether two locators name the same place. */
export function samePlace(a: Locator | null | undefined, b: Locator | null | undefined): boolean {
  if (!a || !b) return false
  const near = (x?: number, y?: number) =>
    x === y || (x !== undefined && y !== undefined && Math.abs(x - y) < 1e-9)
  return (
    a.href === b.href &&
    a.locations?.position === b.locations?.position &&
    near(a.locations?.progression, b.locations?.progression) &&
    near(a.locations?.totalProgression, b.locations?.totalProgression) &&
    (a.locations?.fragments ?? []).join() === (b.locations?.fragments ?? []).join()
  )
}

/** Whether a failed save can never succeed as it is, so asking again is no use. */
export function isRefusedForGood(error: unknown): boolean {
  return (
    error instanceof ApiError &&
    error.status >= 400 &&
    error.status < 500 &&
    ![401, 408, 409, 429].includes(error.status)
  )
}
