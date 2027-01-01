import { Show } from "solid-js"
import { buttonVariants } from "../../components/ui/button.tsx"
import type { Rights } from "../sites/api.ts"

/** Only secure web links are followed, since they come from a site. */
function safeLink(address: string | null): string | undefined {
  try {
    const url = new URL(address ?? "")
    return url.protocol === "https:" ? url.href : undefined
  } catch {
    return undefined
  }
}

/** Whether a source said anything about the terms something came with. */
export const hasTerms = (rights: Rights | null | undefined): rights is Rights =>
  Boolean(rights && (rights.license || rights.attribution || safeLink(rights.sourceUrl)))

/**
 * The terms something openly licensed came with, as its source gave them:
 * the license, the credit it asks for and where it's from.
 */
export function RightsNote(props: { rights: Rights }) {
  const link = buttonVariants({ variant: "link", size: "inline" })
  return (
    <section class="grid gap-2 border-t pt-4 text-[15px]" aria-label="License and credit">
      <Show when={props.rights.license}>
        {(license) => (
          <p>
            License:{" "}
            <Show when={safeLink(props.rights.licenseUrl)} fallback={license()}>
              {(href) => (
                <a href={href()} target="_blank" rel="noopener noreferrer" class={link}>
                  {license()}
                </a>
              )}
            </Show>
          </p>
        )}
      </Show>
      <Show when={props.rights.attribution}>
        <p class="text-muted-foreground [overflow-wrap:anywhere]">{props.rights.attribution}</p>
      </Show>
      <Show when={safeLink(props.rights.sourceUrl)}>
        {(href) => (
          <p>
            <a href={href()} target="_blank" rel="noopener noreferrer" class={link}>
              See it on its site
            </a>
          </p>
        )}
      </Show>
    </section>
  )
}
