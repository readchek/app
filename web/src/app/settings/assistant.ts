/** Whether `version`, such as "0.6.0", is at least `major.minor`. */
export function atLeast(version: string, major: number, minor: number): boolean {
  const [a, b] = version.split(".").map((part) => Number.parseInt(part, 10))
  if (a === undefined || b === undefined || Number.isNaN(a) || Number.isNaN(b)) return false
  return a > major || (a === major && b >= minor)
}

/**
 * `word` as one argument of a shell command. A server's address is put in
 * a line people paste into a terminal, and an address may hold characters
 * a shell acts on, such as `;` and `$`. One made only of characters no
 * shell reads into stays as it is; any other is single-quoted, the one
 * quoting a POSIX shell takes literally, with each quote inside it closed,
 * escaped and opened again.
 */
export function shellWord(word: string): string {
  if (/^[A-Za-z0-9._~/:-]+$/.test(word)) return word
  return `'${word.replaceAll("'", "'\\''")}'`
}

/**
 * How an AI assistant reaches `server`: straight at its `/mcp` when the
 * server has one and an https address, as MCP clients ask for, and through
 * the npm package on this computer otherwise.
 */
export function assistantCommands(server: string, version: string | undefined): string[] {
  const remote = server.startsWith("https://") && version !== undefined && atLeast(version, 0, 6)
  return remote
    ? [`claude mcp add --transport http chek ${shellWord(`${server}/mcp`)}`]
    : ["npx -y @readchek/mcp login", "npx -y @readchek/mcp install"]
}
