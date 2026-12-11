---
name: Ad-block proxy skips top-level navigations; stubs close their pipes; class/id queries are capped
description: Three hardening decisions from review item 14 (2026-12-10): where the URL loader proxy is not installed, why stub responses drop their pipes at once, and the limits on renderer class/id queries
---

Decided 2026-12-10 (read in source; built, not separately measured).

- **No proxy for a top-level navigation's factory** (`bone_adblock.cc`): its only request is the document, which
  `Match()` always allows (`main_frame`); blocked documents are `DocumentThrottle`'s job. Skipped when
  `type == kNavigation` and the frame has no parent or outer document. Subframe and fenced-frame navigations keep the
  proxy (their requests are matched as `sub_frame`). A navigation with no frame is still proxied (conservative).
- **Stub responses close both pipes after `OnComplete`** (`adblock_url_loader_factory.cc` `ServeStub`):
  `network::URLLoader` deletes itself right after completing, so clients already handle the loader pipe closing;
  messages sent on the client pipe before it closes are delivered. The old holder kept both pipes until the client
  disconnected, one leak per stub for a client that never did. The blocked path already dropped them.
- **Class/id query limits**: `content_cosmetic.js` follows at most 20,000 class and 20,000 id names per document,
  skips names over 256 characters, and sends at most 1,000 of each per message. `CosmeticFilterAgent` queues at
  most 10,000 and sends at most 1,000 of each per query. `CosmeticFiltersHost::HiddenClassIdSelectors` answers
  nothing for more than 1,000 classes or ids (or 10,000 exceptions), so a compromised renderer cannot make the
  engine walk unbounded lists. A page that mints random class names forever simply stops being followed; no generic
  rule names a random name.
