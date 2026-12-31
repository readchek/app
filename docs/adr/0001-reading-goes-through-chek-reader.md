# 0001: Reading goes through Chek Reader

Accepted 2026-10.

**Context.** Other apps use the reading engine, and the iOS, Android and web
apps need the same positions.

**Decision.** Opening, laying out and paging publications belong to
[chek-reader](https://github.com/readchek/chek-reader). Positions are its
`Locator` values, stored as Readium-compatible JSON. When an app needs something
the reader can't do, change the package.

**Consequences.** A reading fix may take a change in two repositories and a new
reader version in each app. Android draws comics and PDFs natively.
