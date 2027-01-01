import { Show, createSignal } from "solid-js"
import { Button } from "../components/ui/button.tsx"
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
import { FolderPicker } from "./FolderPicker.tsx"
import type { KavitaSource, KomgaSource } from "./api.ts"

// Where a library's books come from, asked for when it's added and again
// when it moves.

/** A folder on the server, typed or chosen from a list. */
export function FolderField(props: {
  value: string
  onChange: (path: string) => void
  /** Called when the folder was chosen from the list rather than typed. */
  onPick?: (path: string) => void
}) {
  const [picking, setPicking] = createSignal(false)
  return (
    <>
      <TextField name="path" value={props.value} onChange={props.onChange} required>
        <TextFieldLabel>Folder</TextFieldLabel>
        <span class="flex gap-2">
          <TextFieldInput
            placeholder="/books"
            autocapitalize="off"
            spellcheck={false}
            class="font-mono text-[15px]"
            dir="ltr"
          />
          <Button
            type="button"
            variant="outline"
            class="h-12 shrink-0"
            onClick={() => setPicking(true)}
          >
            Browse
          </Button>
        </span>
        <TextFieldDescription>
          The path on the server. With Docker, the path inside the container.
        </TextFieldDescription>
      </TextField>
      <FolderPicker
        open={picking()}
        onOpenChange={setPicking}
        start={props.value}
        onPick={(picked) => {
          props.onChange(picked)
          props.onPick?.(picked)
        }}
      />
    </>
  )
}

export type SourceType = "komga" | "kavita"

export const sourceName = (type: SourceType) => (type === "komga" ? "Komga" : "Kavita")

/** The settings that [`SourceFields`] asked for, as the server takes them. */
export function sourceSettings(
  type: SourceType,
  form: FormData,
  writeProgress: boolean,
): { komga: KomgaSource } | { kavita: KavitaSource } {
  const field = (key: string) => String(form.get(key) ?? "").trim()
  const url = field("url")
  if (type === "komga" && form.has("username")) {
    const password = String(form.get("password"))
    return { komga: { url, username: field("username"), password, writeProgress } }
  }
  const settings = { url, apiKey: field("apiKey"), writeProgress }
  return type === "komga" ? { komga: settings } : { kavita: settings }
}

/** A Komga or Kavita server's address and the account Chek signs in with. */
export function SourceFields(props: { type: SourceType; url?: string }) {
  const [signIn, setSignIn] = createSignal<"key" | "password">("key")
  return (
    <>
      <TextField name="url" defaultValue={props.url} required>
        <TextFieldLabel>{sourceName(props.type)} address</TextFieldLabel>
        <TextFieldInput
          type="url"
          placeholder={
            props.type === "komga" ? "https://komga.example.com" : "https://kavita.example.com"
          }
          autocapitalize="off"
          spellcheck={false}
        />
        <TextFieldDescription>
          As the Chek server reaches it, such as{" "}
          {props.type === "komga" ? "http://komga:25600" : "http://kavita:5000"} on the same Docker
          network.
        </TextFieldDescription>
      </TextField>
      <Show
        when={props.type === "komga"}
        fallback={
          <TextField name="apiKey" required>
            <TextFieldLabel>API key</TextFieldLabel>
            <TextFieldInput autocomplete="off" spellcheck={false} />
            <TextFieldDescription>
              From the account's settings page in Kavita. The account needs the download role.
            </TextFieldDescription>
          </TextField>
        }
      >
        <RadioGroup value={signIn()} onChange={(value) => setSignIn(value as "key" | "password")}>
          <RadioGroupLabel class="mb-1">Sign in to Komga with</RadioGroupLabel>
          <div class="divide-y border-y">
            <RadioGroupItem value="key">
              <RadioGroupItemLabel>An API key</RadioGroupItemLabel>
              <RadioGroupItemDescription>
                Made in Komga's account settings.
              </RadioGroupItemDescription>
            </RadioGroupItem>
            <RadioGroupItem value="password">
              <RadioGroupItemLabel>Email and password</RadioGroupItemLabel>
              <RadioGroupItemDescription>Use an account made for Chek.</RadioGroupItemDescription>
            </RadioGroupItem>
          </div>
        </RadioGroup>
        <Show
          when={signIn() === "password"}
          fallback={
            <TextField name="apiKey" required>
              <TextFieldLabel>API key</TextFieldLabel>
              <TextFieldInput autocomplete="off" spellcheck={false} />
            </TextField>
          }
        >
          <TextField name="username" required>
            <TextFieldLabel>Email</TextFieldLabel>
            <TextFieldInput type="email" autocomplete="off" />
          </TextField>
          <TextField name="password" required>
            <TextFieldLabel>Password</TextFieldLabel>
            <TextFieldInput type="password" autocomplete="off" />
          </TextField>
        </Show>
        <p class="text-sm text-muted-foreground">
          The account needs Komga's page streaming and file download roles. Chek keeps these details
          on the server and never shows them again.
        </p>
      </Show>
    </>
  )
}
