/** Whether `version`, such as "0.6.0", is at least `major.minor`. */
export function atLeast(version: string, major: number, minor: number): boolean {
  const [a, b] = version.split(".").map((part) => Number.parseInt(part, 10))
  if (a === undefined || b === undefined || Number.isNaN(a) || Number.isNaN(b)) return false
  return a > major || (a === major && b >= minor)
}

/**
 * How an AI assistant reaches `server`: straight at its `/mcp` when the
 * server has one and an https address, as MCP clients ask for, and through
 * the npm package on this computer otherwise.
 */
export function assistantCommands(server: string, version: string | undefined): string[] {
  const remote = server.startsWith("https://") && version !== undefined && atLeast(version, 0, 6)
  return remote
    ? [`claude mcp add --transport http chek ${server}/mcp`]
    : ["npx -y @readchek/mcp login", "npx -y @readchek/mcp install"]
}
