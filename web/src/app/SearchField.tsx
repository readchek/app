import { createSignal, onCleanup } from "solid-js"
import { Search } from "../components/icons.tsx"
import { TextField, TextFieldInput, TextFieldLabel } from "../components/ui/text-field.tsx"

/** The search field above a grid. `onSearch` gets what's typed once typing pauses for `delay` milliseconds. */
export function SearchField(props: {
  /** What's searched, once its name is known. */
  name: string
  initial?: string
  delay: number
  onSearch: (query: string) => void
}) {
  const [typed, setTyped] = createSignal(props.initial ?? "")
  let timer: ReturnType<typeof setTimeout> | undefined
  // Leaving mid-pause mustn't search, which can navigate back here.
  onCleanup(() => clearTimeout(timer))
  const type = (value: string) => {
    setTyped(value)
    clearTimeout(timer)
    timer = setTimeout(() => props.onSearch(value.trim()), props.delay)
  }
  return (
    <TextField
      value={typed()}
      onChange={type}
      class="relative mb-8 block max-w-md flex-1 [&>svg]:absolute [&>svg]:top-1/2 [&>svg]:left-3.5 [&>svg]:size-[18px] [&>svg]:-translate-y-1/2 [&>svg]:text-muted-foreground"
    >
      <Search />
      <TextFieldLabel class="sr-only">Search {props.name}</TextFieldLabel>
      <TextFieldInput
        type="search"
        class="ps-10"
        placeholder={props.name ? `Search ${props.name}` : "Search"}
      />
    </TextField>
  )
}
