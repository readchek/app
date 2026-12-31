import { type JSX, createSignal } from "solid-js"
import { serverInfo } from "../../admin/api.ts"
import { Button, buttonVariants } from "../../components/ui/button.tsx"
import { createResource } from "../../lib/resource.ts"
import { type Account, host } from "../accounts.ts"
import { assistantCommands } from "./assistant.ts"

/**
 * The other ways to use this server: the apps, an AI assistant and OPDS
 * readers. Each asks for the server's address, so it's here to copy rather
 * than left for people to work out from the address bar.
 */
export function Connect(props: { account: Account }) {
  // Asked only to choose the assistant's command; without an answer the
  // npm package's commands show, which work with every server.
  const [info] = createResource(
    () => props.account.server,
    (server) => serverInfo(server).catch(() => undefined),
  )
  const commands = () => assistantCommands(props.account.server, info()?.version)
  const link = buttonVariants({ variant: "link", size: "inline" })

  return (
    <section class="min-w-0">
      <h2 class="mb-1 text-sm font-semibold">Apps and assistants</h2>
      <p class="mb-3 text-[15px] text-muted-foreground">
        Read this library in the Chek apps, or open it to an AI assistant or another reading app.
      </p>
      <ul class="divide-y border-y">
        <Way
          title="Chek for iPhone, iPad and Android"
          detail={
            <>
              In the app, add a shared library with this address, then your name and password. Your
              place follows you between devices.{" "}
              <a href="https://chek.page" target="_blank" rel="noopener" class={link}>
                Get the app
              </a>
            </>
          }
        >
          <Copyable text={host(props.account.server)} label="address" />
        </Way>
        <Way
          title="AI assistants"
          detail={
            <>
              Claude, Codex and other MCP clients can search this library, pick up your place and
              export a chapter as a PDF, with the same access you have. Run{" "}
              {commands().length > 1 ? "these" : "this"} in a terminal.{" "}
              <a href="https://docs.chek.page/api/mcp/" target="_blank" rel="noopener" class={link}>
                How it works
              </a>
            </>
          }
        >
          {commands().map((command) => (
            <Copyable text={command} label={`command ${command}`} />
          ))}
        </Way>
        <Way
          title="OPDS readers"
          detail={
            <>
              KOReader, Thorium and other OPDS 2 readers browse this library with your name and
              password.{" "}
              <a
                href="https://docs.chek.page/self-hosting/opds/"
                target="_blank"
                rel="noopener"
                class={link}
              >
                About OPDS
              </a>
            </>
          }
        >
          <Copyable text={`${props.account.server}/opds/v2/catalog`} label="catalog address" />
        </Way>
      </ul>
    </section>
  )
}

function Way(props: { title: string; detail: JSX.Element; children: JSX.Element }) {
  return (
    <li class="grid min-w-0 gap-2 py-4">
      <h3 class="font-sans text-[15px] font-semibold">{props.title}</h3>
      <p class="text-[15px] leading-relaxed text-muted-foreground">{props.detail}</p>
      <div class="grid min-w-0 gap-2">{props.children}</div>
    </li>
  )
}

/** A line of text to paste somewhere else, with a button that copies it. */
function Copyable(props: { text: string; label: string }) {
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
