import { type ComponentProps, Show, splitProps } from "solid-js"
import { Spinner } from "./icons.tsx"
import { Button } from "./ui/button.tsx"

/** A button that spins while what it asked for is on its way. It can't be pressed until then. */
export function BusyButton(props: ComponentProps<typeof Button<"button">> & { busy: boolean }) {
  const [local, others] = splitProps(props, ["busy", "disabled", "children"])
  return (
    <Button {...others} disabled={local.disabled ?? local.busy}>
      <Show when={local.busy}>
        <Spinner />
      </Show>
      {local.children}
    </Button>
  )
}
