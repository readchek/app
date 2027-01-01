import { TextField, TextFieldInput, TextFieldLabel } from "./ui/text-field.tsx"

// The fields of the forms that sign in to a Chek server: the web app's, the
// admin panel's and the content settings page's. A form reads them by name.

/** The address of the server to sign in to, as `server`. */
export function ServerAddress(props: { value: string }) {
  return (
    <TextField name="server" defaultValue={props.value} required>
      <TextFieldLabel>Server address</TextFieldLabel>
      <TextFieldInput
        placeholder="chek.example.com"
        autocomplete="url"
        inputmode="url"
        autocapitalize="off"
        spellcheck={false}
      />
    </TextField>
  )
}

/** Who's signing in, as `name` and `password`. */
export function NameAndPassword() {
  return (
    <>
      <TextField name="name" required>
        <TextFieldLabel>Name</TextFieldLabel>
        <TextFieldInput autocomplete="username" autocapitalize="off" />
      </TextField>
      <TextField name="password" required>
        <TextFieldLabel>Password</TextFieldLabel>
        <TextFieldInput type="password" autocomplete="current-password" />
      </TextField>
    </>
  )
}
