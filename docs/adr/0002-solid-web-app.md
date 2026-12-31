# 0002: The web app is SolidJS with solid-ui

Accepted 2026-10-28.

**Context.** Hand-rolled components built on Kobalte drifted from one screen to
the next.

**Decision.** The web app is SolidJS with TanStack Router, never React. Components
come from solid-ui's source, restyled with the brand tokens, with animations cut
to a short fade and a slight scale. Solid stays on 1.9 while Kobalte 2 is in
alpha.

**Consequences.** Copy a missing component from solid-ui rather than writing one.
