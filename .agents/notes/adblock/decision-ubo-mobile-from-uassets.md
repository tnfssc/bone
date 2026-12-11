---
name: uBO filters-mobile.txt bundled as its own list, fetched from uAssets
description: ubo-filters !#includes filters-mobile.txt under env_mobile; Brave's mirror lacks it, so lists.json marks it "source": "upstream" and fetch_filter_lists.py downloads it from its own URL
---

Decided 2026-12-10.

- [read] `ubo-filters` (filters.txt) pulls `filters-mobile.txt` with `!#include` inside `!#if env_mobile`. Bone's
  engine does not follow `!#include`, and the file was not one of the bundled lists, so mobile-only uBO rules were
  missing on a mobile browser.
- [read] `scripts/fetch_filter_lists.py` takes lists from Brave's list mirror (files named by md5 of the source URL);
  the mirror does not carry filters-mobile.txt (checked: no file for its URL).
- Fix: `src/adblock/data/lists.json` entry `ubo-filters-mobile` (GPL-3.0, like the other uBO lists) with
  `"source": "upstream"`; the fetch script downloads such a list from its `url` instead of the mirror. Updates come
  from `ublockorigin.github.io/uAssets/filters/filters-mobile.txt` like the other uBO lists. 102 rules at fetch.
- [seen] Built into the dev-x64 catalog; on example.com its generic rule `html[lang="tr"] > body.has-footer-ad…
  a.pageskin-mobile-wrapper` (only in this list) hid a matching element (emulator, 2026-12-10). The same
  rule did not fire on a `http://localhost` test page; not traced (generic cosmetics may skip local hosts).
