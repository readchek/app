/** What to tell someone about a request that failed. */
export function message(error: unknown, otherwise = "Something went wrong. Try again."): string {
  return error instanceof Error ? error.message : otherwise
}
