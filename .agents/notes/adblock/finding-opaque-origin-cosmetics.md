---
name: Cosmetic filtering skipped documents with opaque origins
description: A sandboxed srcdoc/data frame got no element hiding because the renderer asked for rules with the opaque origin's empty URL; it now uses the precursor (creator) origin, as the network side does
---

Found 2026-12-10 from review item 7; reproduced on emulator-5554 with the old build and
`.tmp/reviewfix1/www/frames.html` (EasyList's generic `##.ad--300x250` in each frame): the ad in an
`<iframe sandbox="allow-scripts" srcdoc=...>` stayed visible (`.tmp/reviewfix1/r7-before.png`); plain srcdoc,
a sandboxed about:blank written by its parent, and a page served with `Content-Security-Policy: sandbox`
(`csp.html`, its http URL is used directly) were already hidden.

Cause [read]: `CosmeticFilterAgent::ReadyToCommitNavigation` takes the rules URL from the document URL for http(s),
else from `frame->GetSecurityOrigin()`; `url::Origin::GetURL()` of an opaque origin is empty, so the agent returned
before asking. The top-level site for the per-site switch had the same hole (an opaque top skipped the check).

Fix: both use `GetTupleOrPrecursorTupleIfOpaque()` (the origin that created the document), matching
`AdblockURLLoaderFactory::Match`. A sandboxed frame is still its creator's content for filtering purposes; rules
for its own scheme (none for about:/data:) would not apply anyway.
