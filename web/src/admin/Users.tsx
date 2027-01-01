import { For, Match, Switch } from "solid-js"
import { createResource } from "../lib/resource.ts"
import { Link } from "@tanstack/solid-router"
import { Failure } from "../components/Notice.tsx"
import { ChevronRight } from "../components/icons.tsx"
import { Badge } from "../components/ui/badge.tsx"
import { buttonVariants } from "../components/ui/button.tsx"
import type { User } from "../api.ts"
import { Heading, adminSession } from "./AdminShell.tsx"
import { libraries, users } from "./api.ts"
import { LoadingRows } from "./parts.tsx"
import { call, count } from "./util.ts"

export function Users() {
  const session = adminSession()
  const [people, { refetch }] = createResource(() => call(users(session)))
  const [all] = createResource(() => call(libraries(session)))

  // Grants can name libraries that were deleted since, so only live ones count.
  const access = (user: User) => {
    if (user.role === "admin") return "Every library"
    if (all.error) return "Couldn't load libraries"
    const live = all()
    // Until libraries answer, say nothing rather than "No libraries yet".
    if (!live) return ""
    const granted = live.filter((l) => user.libraryIds.includes(l.id))
    if (granted.length === 0) return "No libraries yet"
    if (granted.length <= 2) return granted.map((l) => l.name).join(" and ")
    return count(granted.length, "library", "libraries")
  }

  return (
    <>
      <Heading title="People" lead="Who can sign in, and which libraries each reader sees.">
        <Link to="/admin/users/new" class={buttonVariants({ size: "sm" })}>
          Add person
        </Link>
      </Heading>
      <Switch>
        <Match when={people.error}>
          <Failure error={people.error} retry={() => void refetch()} />
        </Match>
        <Match when={people()}>
          {(items) => (
            <ul class="divide-y border-y">
              <For each={items()}>
                {(user) => (
                  <li>
                    <Link
                      to="/admin/users/$userId"
                      params={{ userId: String(user.id) }}
                      class="-mx-3 flex items-center gap-4 rounded-xl px-3 py-4 transition-colors hover:bg-muted/60"
                    >
                      <span class="grid min-w-0 flex-1 gap-0.5">
                        <span class="flex items-center gap-2 font-semibold">
                          <span class="truncate">{user.name}</span>
                          {user.id === session.user.id && <Badge variant="outline">You</Badge>}
                        </span>
                        <span class="truncate text-[15px] text-muted-foreground">
                          {access(user)}
                        </span>
                      </span>
                      <Badge variant={user.role === "admin" ? "default" : "secondary"}>
                        {user.role === "admin" ? "Admin" : "Reader"}
                      </Badge>
                      <ChevronRight />
                    </Link>
                  </li>
                )}
              </For>
            </ul>
          )}
        </Match>
        <Match when={true}>
          <LoadingRows widths={["w-28", "w-44"]} />
        </Match>
      </Switch>
    </>
  )
}
