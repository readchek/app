---
name: update-demo
description: Change the books demo.chek.page shows by taking a new snapshot.
---

The demo answers the API from a snapshot pinned in `web/demo-snapshot.json`.

1. Seed a Chek server with readchek/chek's `deploy/demo`.
2. In `web/`: `bun scripts/demo-snapshot.ts <server> <name> <password>`. It
   resumes if interrupted.
3. `bun scripts/demo-pack.ts` to pack it into parts.
4. Upload the parts to where `demo-snapshot.json` points. This publishes files,
   so it needs a maintainer's approval.
5. Commit `demo-snapshot.json` and check it locally with `bun run dev:demo`.

Show only public domain or openly licensed books, with their credits.
