import type { JSX, ValidComponent } from "solid-js"
import { createContext, splitProps, useContext } from "solid-js"

import type { PolymorphicProps } from "@kobalte/core/polymorphic"
import * as ToggleGroupPrimitive from "@kobalte/core/toggle-group"
import type { VariantProps } from "class-variance-authority"

import { cn } from "../../lib/cn.ts"
import { toggleVariants } from "./toggle.tsx"

// solid-ui's toggle group. With the segmented variant it's Chek's segmented
// control: a muted track with the pressed choice lifted out of it.

const ToggleGroupContext = createContext<VariantProps<typeof toggleVariants>>({
  size: "default",
  variant: "default",
})

type ToggleGroupRootProps<T extends ValidComponent = "div"> =
  ToggleGroupPrimitive.ToggleGroupRootProps<T> &
    VariantProps<typeof toggleVariants> & { class?: string | undefined; children?: JSX.Element }

const ToggleGroup = <T extends ValidComponent = "div">(
  props: PolymorphicProps<T, ToggleGroupRootProps<T>>,
) => {
  const [local, others] = splitProps(props as ToggleGroupRootProps, [
    "class",
    "children",
    "size",
    "variant",
  ])

  return (
    <ToggleGroupPrimitive.Root
      class={cn(
        "flex items-center justify-center gap-1",
        local.variant === "segmented" && "grid auto-cols-fr grid-flow-col rounded-xl bg-muted p-1",
        local.class,
      )}
      {...others}
    >
      <ToggleGroupContext.Provider
        value={{
          get size() {
            return local.size
          },
          get variant() {
            return local.variant
          },
        }}
      >
        {local.children}
      </ToggleGroupContext.Provider>
    </ToggleGroupPrimitive.Root>
  )
}

type ToggleGroupItemProps<T extends ValidComponent = "button"> =
  ToggleGroupPrimitive.ToggleGroupItemProps<T> &
    VariantProps<typeof toggleVariants> & { class?: string | undefined }

const ToggleGroupItem = <T extends ValidComponent = "button">(
  props: PolymorphicProps<T, ToggleGroupItemProps<T>>,
) => {
  const [local, others] = splitProps(props as ToggleGroupItemProps, ["class", "size", "variant"])
  const context = useContext(ToggleGroupContext)
  return (
    <ToggleGroupPrimitive.Item
      class={cn(
        toggleVariants({
          size: context.size || local.size,
          variant: context.variant || local.variant,
        }),
        local.class,
      )}
      // Kobalte takes Escape to mean "press nothing", which would keep the
      // dialog the group is in from closing on it.
      onKeyDown={(event: KeyboardEvent) => {
        if (event.key === "Escape") event.stopPropagation()
      }}
      {...others}
    />
  )
}

export { ToggleGroup, ToggleGroupItem }
