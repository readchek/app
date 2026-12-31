# 0004: The demo runs on no server

Accepted 2026-10-28.

**Context.** A live demo server was one more thing to run and could be changed by
visitors.

**Decision.** demo.chek.page is the web app built with `--mode demo`. It answers
the API in the browser from a pinned snapshot, and a Worker answers the same API
for the apps' Try the Demo.

**Consequences.** A new API call the web app or the apps make also needs an answer
in `web/src/demo`, or the demo breaks.
