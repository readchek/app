/**
 * Which part of a long grid to draw. The grid is cut into chunks of whole
 * rows; chunks near the screen are drawn and the rest are stood in for by
 * a spacer as tall as they were, so the page keeps its length and its place.
 */
export type GridWindow = {
  /** The first and last chunk to draw. */
  first: number
  last: number
  /** The height of the spacers that stand in for the chunks before and after, 0 for none. */
  before: number
  after: number
}

/**
 * The chunks within `margin` of the screen. `heights` holds each chunk's
 * measured height, with gaps for chunks never drawn, which count as
 * `estimate`. `top` is where the grid starts relative to the top of the
 * screen, so it is negative once the grid is scrolled past. At least one
 * chunk is always drawn.
 */
export function gridWindow(
  chunks: number,
  heights: readonly (number | undefined)[],
  estimate: number,
  gap: number,
  top: number,
  screen: number,
  margin: number,
): GridWindow {
  if (chunks <= 0) return { first: 0, last: 0, before: 0, after: 0 }
  const height = (index: number) => heights[index] ?? estimate
  let first = -1
  let last = -1
  let y = top
  for (let index = 0; index < chunks; index++) {
    const end = y + height(index)
    if (end > -margin && y < screen + margin) {
      if (first < 0) first = index
      last = index
    } else if (first >= 0) break
    y = end + gap
  }
  // Scrolled past the grid, or not down to it yet: keep the nearest end.
  if (first < 0) first = last = top > 0 ? 0 : chunks - 1
  const span = (from: number, to: number) => {
    let sum = 0
    for (let index = from; index < to; index++) sum += height(index)
    return to > from ? sum + gap * (to - from - 1) : 0
  }
  return { first, last, before: span(0, first), after: span(last + 1, chunks) }
}

/** What a long grid draws: runs of chunks, with spacers around and between them. */
export type GridLayout = {
  /** The first and last chunk of each run, in order. One run, or two when a chunk is kept away from the screen. */
  runs: (readonly [number, number])[]
  /** The spacer before the first run, between runs, and after the last: one more than there are runs, 0 for none. */
  spacers: number[]
}

/**
 * The chunks near the screen, as `gridWindow` finds them, and the chunk
 * `keep` when it is somewhere else. A card with keyboard focus has to stay
 * on the page after it is scrolled away, or focus falls back to the page
 * and the next Tab starts from the top.
 */
export function gridLayout(
  chunks: number,
  heights: readonly (number | undefined)[],
  estimate: number,
  gap: number,
  top: number,
  screen: number,
  margin: number,
  keep?: number,
): GridLayout {
  const near = gridWindow(chunks, heights, estimate, gap, top, screen, margin)
  if (chunks <= 0) return { runs: [[0, 0]], spacers: [0, 0] }
  const span = (from: number, to: number) => {
    let sum = 0
    for (let index = from; index < to; index++) sum += heights[index] ?? estimate
    return to > from ? sum + gap * (to - from - 1) : 0
  }
  // The kept chunk comes with the one on each side, so Tab and Shift+Tab
  // from a card at its edge land on a card that is there. Kept chunks that
  // touch the window just make the window longer.
  let { first, last } = near
  const runs: (readonly [number, number])[] = []
  if (keep !== undefined && keep >= 0 && keep < chunks) {
    const from = Math.max(0, keep - 1)
    const to = Math.min(chunks - 1, keep + 1)
    if (to < first - 1) runs.push([from, to])
    else if (from > last + 1) runs.push([from, to])
    else {
      first = Math.min(first, from)
      last = Math.max(last, to)
    }
  }
  if (runs[0] && runs[0][0] > last) runs.unshift([first, last])
  else runs.push([first, last])
  const spacers = [span(0, runs[0]![0])]
  for (let run = 0; run < runs.length; run++) {
    const next = runs[run + 1]
    spacers.push(span(runs[run]![1] + 1, next ? next[0] : chunks))
  }
  return { runs, spacers }
}
