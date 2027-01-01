import { BookOpen, Building, Gear, Globe } from "../components/icons.tsx"

// The app's places, as the iOS app's tabs. On a wide window they're a
// sidebar, as on iPad; in a narrower window, such as half a laptop's
// screen, the sidebar keeps only its icons, as a website's rail does; on a
// phone they're a bar along the bottom. Search isn't one: it opens over
// every screen, from the top of either.
export const places = [
  { to: "/", label: "Reading Now", icon: BookOpen },
  { to: "/shared", label: "Shared", icon: Building },
  { to: "/sites", label: "Sites", icon: Globe },
  { to: "/settings", label: "Settings", icon: Gear },
] as const
