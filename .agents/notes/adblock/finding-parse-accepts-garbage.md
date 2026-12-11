---
name: adblock-rust accepts almost any line, so "it parsed" proves nothing
description: Why the list updater checks a download's shape and rule count instead of adblock-rust's parse result (measured on the host, 2026-12-10)
---

**[host]** With `adblock::lists::parse_filter` (adblock-rust 0.13.6, `.tmp/listupd1/hosttool stats`):
- An HTML error page: 3 of 3 non-blank lines parse as valid network filters.
- Pretty-printed JSON: 5 valid, 3 unsupported, 0 errors.
- The bundled lists reject 0-16% of their rule lines (`ubo-privacy` 16.2%, `ubo-quick-fixes` 11.7%, EasyList
  3.4%), so an error-rate threshold would sit right where real lists already are.

`FilterSet::add_filter_list` itself only fails on invalid UTF-8.

So a fetched list is judged before parsing (`ListUpdater` `Validate`, `list_preprocessor.h`): UTF-8; the first
non-blank line is a `!` comment or `[Adblock`/`[uBlock` header (every list Bone uses starts that way, an HTML or
JSON body does not); balanced `!#if`/`!#endif`; and at least half the rule lines of the copy it replaces (lists of
20 rules or fewer exempt). Truncated transfers are caught one layer down: the network stack fails the request on a
short `Content-Length` or chunked body.
