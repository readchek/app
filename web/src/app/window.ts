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
