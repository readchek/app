import { createSignal } from "solid-js"
import { Button } from "./ui/button.tsx"

/** A line of text to paste somewhere else, with a button that copies it. */
export function Copyable(props: { text: string; label: string }) {
  const [copied, setCopied] = createSignal(false)
  let line: HTMLElement | undefined
  const copy = async () => {
    try {
      await navigator.clipboard.writeText(props.text)
    } catch {
      // A page on plain http, as a home server's often is, has no
      // clipboard to write to. Copying the selected line still works there.
      if (!line) return
      const selection = getSelection()
      selection?.selectAllChildren(line)
      const done = document.execCommand("copy")
      if (!done) return
      selection?.removeAllRanges()
    }
    setCopied(true)
    setTimeout(() => setCopied(false), 2000)
  }
  return (
    <div class="flex min-w-0 items-center gap-2">
      <code
        ref={(element) => (line = element)}
        class="min-w-0 flex-1 overflow-x-auto rounded-lg bg-muted px-3 py-2 font-mono text-[13px] whitespace-nowrap select-all"
        dir="ltr"
        // A long line scrolls, so the arrow keys need a way in.
        tabindex={0}
      >
        {props.text}
      </code>
      <Button
        variant="outline"
        size="sm"
        class="shrink-0"
        aria-label={`Copy ${props.label}`}
        onClick={() => void copy()}
      >
        <span aria-live="polite">{copied() ? "Copied" : "Copy"}</span>
      </Button>
    </div>
  )
}
