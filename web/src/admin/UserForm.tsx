import { For, Match, Show, Switch, createSignal } from "solid-js"
import { BusyButton } from "../components/BusyButton.tsx"
import { Copyable } from "../components/Copyable.tsx"
import { Failure, StatusNotice } from "../components/Notice.tsx"
import { createResource } from "../lib/resource.ts"
import { createTask } from "../lib/task.ts"
import { Link, useNavigate, useParams } from "@tanstack/solid-router"
import type { Role, User } from "../api.ts"
import { Button, buttonVariants } from "../components/ui/button.tsx"
import { Checkbox, CheckboxLabel } from "../components/ui/checkbox.tsx"
import { Dialog, DialogContent } from "../components/ui/dialog.tsx"
import {
  TextField,
  TextFieldDescription,
  TextFieldInput,
  TextFieldLabel,
} from "../components/ui/text-field.tsx"
import {
  RadioGroup,
  RadioGroupItem,
  RadioGroupItemDescription,
  RadioGroupItemLabel,
  RadioGroupLabel,
} from "../components/ui/radio-group.tsx"
import { Skeleton } from "../components/ui/skeleton.tsx"
import { Heading, adminSession } from "./AdminShell.tsx"
import { createUser, deleteUser, libraries, updateUser, users } from "./api.ts"
import { Section, ConfirmRemoval } from "./parts.tsx"
import { ago, call } from "./util.ts"
import { onlyHere } from "./words.ts"

export function NewUser() {
  return <UserForm />
}

export function EditUser() {
  const session = adminSession()
  const params = useParams({ from: "/admin/users/$userId" })
  const [found, { refetch }] = createResource(
    () => Number(params().userId),
    async (id) => {
      const user = (await call(users(session))).find((u) => u.id === id)
      if (!user) throw new Error("This person's account no longer exists.")
      return user
    },
  )
  return (
    <Switch>
      <Match when={found.error}>
        <Heading title="Person" />
        <Failure error={found.error} retry={() => void refetch()} />
      </Match>
      <Match when={found()}>{(user) => <UserForm user={user()} />}</Match>
      <Match when={true}>
        <div aria-busy="true" class="grid gap-3">
          <p class="sr-only" role="status">
            Loading…
          </p>
          <Skeleton class="h-10 w-48" />
        </div>
      </Match>
    </Switch>
  )
}

/** Adds a person, or changes one: their role, the libraries a reader sees, and their password. */
function UserForm(props: { user?: User }) {
  const session = adminSession()
  const navigate = useNavigate()
  const [all] = createResource(() => call(libraries(session)))
  const [role, setRole] = createSignal<Role>(props.user?.role ?? "reader")
  const [granted, setGranted] = createSignal<number[]>(props.user?.libraryIds ?? [])
  const { busy, status, setStatus, run } = createTask<"save" | "delete">()
  const [confirming, setConfirming] = createSignal(false)

  const editing = () => props.user !== undefined
  const yourself = () => props.user?.id === session.user.id

  const grant = (id: number, on: boolean) =>
    setGranted((ids) => (on ? [...ids, id] : ids.filter((i) => i !== id)))

  const submit = (event: SubmitEvent) => {
    event.preventDefault()
    const element = event.currentTarget as HTMLFormElement
    const form = new FormData(element)
    const password = String(form.get("password") ?? "")
    void run(async () => {
      // Admins see every library, so their grants aren't sent.
      const libraryIds = role() === "reader" ? granted() : []
      if (props.user) {
        await call(
          updateUser(session, props.user.id, {
            ...(yourself() ? {} : { role: role() }),
            libraryIds,
            ...(password ? { password } : {}),
          }),
        )
        element.reset()
        setStatus({
          text: password ? "Saved. The new password signed them out everywhere." : "Saved.",
          ok: true,
        })
      } else {
        const added = await call(
          createUser(session, {
            name: String(form.get("name")).trim(),
            password,
            role: role(),
            libraryIds,
          }),
        )
        // Their page says what to send them.
        void navigate({ to: "/admin/users/$userId", params: { userId: String(added.id) } })
      }
    }, "save")
  }

  const remove = (user: User) =>
    run(async () => {
      await call(deleteUser(session, user.id))
      setConfirming(false)
      void navigate({ to: "/admin/users" })
    }, "delete")

  return (
    <>
      <p class="mb-3 text-sm">
        <Link to="/admin/users" class="font-semibold text-link hover:underline">
          People
        </Link>
      </p>
      <Heading
        title={props.user?.name ?? "Add a person"}
        lead={
          props.user
            ? `Joined ${ago(props.user.createdAt)}.`
            : "They sign in to the Chek app with this name and password."
        }
      />
      <Show when={!yourself() && props.user}>
        {(user) => (
          <div class="mb-10">
            <Section title="How they sign in">
              <p class="text-[15px] leading-relaxed text-muted-foreground">
                Send {user().name} this address, with their name and password. It opens in a
                browser, and in the Chek app it goes in Add Shared Library.
              </p>
              <Copyable text={session.server} label="address" />
              <Show when={onlyHere(session.server)}>
                <p class="text-sm leading-snug text-muted-foreground">
                  This address works only on this computer. From other devices, use this computer's
                  name or address on your network.
                </p>
              </Show>
            </Section>
          </div>
        )}
      </Show>
      <form class="grid gap-8" onSubmit={submit}>
        <Show when={!editing()}>
          <div class="grid gap-4">
            <TextField name="name" required>
              <TextFieldLabel>Name</TextFieldLabel>
              <TextFieldInput autocomplete="off" autocapitalize="off" maxlength={64} />
            </TextField>
            <TextField name="password" required>
              <TextFieldLabel>Password</TextFieldLabel>
              <TextFieldInput type="password" autocomplete="new-password" minlength={8} />
              <TextFieldDescription>
                At least 8 characters. They can change it in the app.
              </TextFieldDescription>
            </TextField>
          </div>
        </Show>

        <RadioGroup
          value={role()}
          disabled={yourself() || busy()}
          onChange={(value) => setRole(value as Role)}
        >
          <RadioGroupLabel class="mb-1">Role</RadioGroupLabel>
          <div class="divide-y border-y">
            <RadioGroupItem value="reader">
              <RadioGroupItemLabel>Reader</RadioGroupItemLabel>
              <RadioGroupItemDescription>
                Reads the libraries you choose below.
              </RadioGroupItemDescription>
            </RadioGroupItem>
            <RadioGroupItem value="admin">
              <RadioGroupItemLabel>Admin</RadioGroupItemLabel>
              <RadioGroupItemDescription>
                Reads every library, and manages libraries, people and extensions.
              </RadioGroupItemDescription>
            </RadioGroupItem>
          </div>
          <Show when={yourself()}>
            <p class="mt-2 text-sm text-muted-foreground">Another admin can change your role.</p>
          </Show>
        </RadioGroup>

        <Show when={role() === "reader"}>
          <fieldset class="grid gap-1">
            <legend class="mb-1 text-sm font-semibold">Libraries they can read</legend>
            <Switch>
              <Match when={all.error}>
                <Failure error={all.error} />
              </Match>
              <Match when={all()?.length === 0}>
                <p class="border-y py-4 text-[15px] text-muted-foreground">
                  No libraries yet.{" "}
                  <Link
                    to="/admin/libraries/new"
                    search={{}}
                    class="font-semibold text-link hover:underline"
                  >
                    Add one
                  </Link>{" "}
                  first.
                </p>
              </Match>
              <Match when={all()}>
                {(items) => (
                  <div class="divide-y border-y">
                    <For each={items()}>
                      {(library) => (
                        <Checkbox
                          class="py-4"
                          checked={granted().includes(library.id)}
                          onChange={(on) => grant(library.id, on)}
                        >
                          <CheckboxLabel class="font-semibold">{library.name}</CheckboxLabel>
                        </Checkbox>
                      )}
                    </For>
                    <Show when={granted().length === 0}>
                      <p class="py-3 text-sm text-muted-foreground">
                        With none chosen, they can sign in but have nothing to read.
                      </p>
                    </Show>
                  </div>
                )}
              </Match>
              <Match when={true}>
                <div class="grid gap-3 border-y py-4">
                  <Skeleton class="h-5 w-40" />
                  <Skeleton class="h-5 w-32" />
                </div>
              </Match>
            </Switch>
          </fieldset>
        </Show>

        <Show when={editing()}>
          <TextField name="password">
            <TextFieldLabel>New password</TextFieldLabel>
            <TextFieldInput type="password" autocomplete="new-password" minlength={8} />
            <TextFieldDescription>
              {yourself()
                ? "Leave empty to keep yours. Your other devices are signed out when it changes."
                : "Leave empty to keep theirs. Setting one signs them out everywhere."}
            </TextFieldDescription>
          </TextField>
        </Show>

        <StatusNotice status={status()} />
        <div class="flex flex-col gap-3 sm:flex-row sm:items-center">
          <BusyButton
            type="submit"
            class="w-full sm:w-auto sm:px-8"
            disabled={busy()}
            busy={busy("save")}
          >
            {editing() ? "Save" : "Add person"}
          </BusyButton>
          <Link
            to="/admin/users"
            class={buttonVariants({ variant: "ghost", class: "w-full sm:w-auto" })}
          >
            {editing() ? "Back" : "Cancel"}
          </Link>
        </div>
      </form>

      <Show when={!yourself() && props.user}>
        {(user) => (
          <>
            <div class="mt-10">
              <Section title="Delete">
                <p class="text-[15px] leading-relaxed text-muted-foreground">
                  Removes their account with their progress, bookmarks and extensions.
                </p>
                <Button
                  variant="outline"
                  class="justify-self-start text-destructive"
                  onClick={() => setConfirming(true)}
                >
                  Delete {user().name}
                </Button>
              </Section>
            </div>
            <Dialog open={confirming()} onOpenChange={setConfirming}>
              <DialogContent>
                <ConfirmRemoval
                  title={`Delete ${user().name}?`}
                  detail="They're signed out everywhere, and their progress, bookmarks and highlights are deleted. This can't be undone."
                  action="Delete account"
                  busy={busy("delete")}
                  disabled={busy()}
                  status={status()}
                  onConfirm={() => void remove(user())}
                  onCancel={() => setConfirming(false)}
                />
              </DialogContent>
            </Dialog>
          </>
        )}
      </Show>
    </>
  )
}
