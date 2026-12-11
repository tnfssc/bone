---
name: Bubble elides a long host at its start
description: A host too long for the address bubble loses its start, not its end, so the registrable domain stays visible; titles and paths still elide at the end
---

Seen on emulator 2026-12-10.

- Before: `qa-nonexistent-xyz-123456.c…`. The end of a host is the registrable domain, the part that says whose page
  it is; cutting it lets `accounts.example.com.evil.test` read as `accounts.example.com…`.
- `BoneBubble.onDraw` uses `TruncateAt.START` when the label has no space or slash (a host), `END` otherwise
  (titles of native pages, e.g. a PDF's file name). Now shows `…-login-verify.example-qa.com`.
- Native pages (PDF viewer, chrome-native://) show the tab title in the bubble instead of the internal URL
  (`chrome-native://pdf/link?url=…` before). `BoneBrowser` re-labels on `onTitleUpdated` for native pages.
