---
name: One engine, uBO semantics, network rules only in stage 1
description: Stage 1 matches with a single adblock-rust engine that blocks first-party matches too, honours exceptions, parses only network rules, never blocks main-frame documents, and has a kBoneAdblock kill switch (decided 2026-12-09)
---

- One engine, `matches(..., force_check_exceptions = true)`, result used via `should_block()` (matched and not
  excepted, `important` wins). No Brave two-engine first-party leniency: uBO uses the same lists this way. Seen
  effect: some first-party paths blocked (The Verge's metrics/GTM/ad-block service worker) without visible
  breakage. Reverse by porting Brave's `ad_block_engine_wrapper` logic if sites break.
- Third-party = `!SameDomainOrHost(url, source, INCLUDE_PRIVATE_REGISTRIES)`; source is the initiator (opaque →
  precursor), or the parent frame for sub-frame navigations.
- `network_only = true` at parse (Bone's `add_filter_list_with_options` in the lifted bridge): smaller engine
  (6.0 vs 9.1 MB DAT) and faster first launch while nothing consumes cosmetic rules. Stage 2 flipped it
  (`kNetworkOnly = false` in `adblock_service.cc`; DAT 8.8 MB with the 2026-12-09 14:33Z lists). Cosmetic rules
  follow the same semantics: they hide first-party content too, with no Brave-style first-party leniency.
- `permission_mask = 1` (Brave's value for its default lists; grants uBO trusted scriptlets). Inert until stage 3.
- Main-frame documents are never blocked: a blocked navigation is an error page with no way through, and uBO's
  strict-blocking page is not in scope.
- `kBoneAdblock` (`BASE_FEATURE`, enabled) disables everything, including the Page info toggle, for bisecting:
  `--disable-features=BoneAdblock`.
