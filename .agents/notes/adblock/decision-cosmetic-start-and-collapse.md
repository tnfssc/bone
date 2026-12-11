---
name: Generic cosmetic hiding starts at document start; blocked elements collapse
description: Bone starts the generic class/id pump at document start, applies the ~560 misc generic selectors as a user stylesheet, and sets should_collapse_initiator on every blocked request so blocked images and frames leave no blank box (decided 2026-12-09)
---

- At document start each frame gets one user stylesheet: site rules plus adblock-rust's misc generic selectors
  (~36 KB, unless `generichide`). The isolated-world script then reports every class and id once.
  - It covers the existing tree and anything a `MutationObserver` sees later.
  - There is one request in flight per frame; the rest are batched behind it.
  - Replies go in as more user stylesheets.
- Device numbers (emulator):
  - About 20 class/id requests per page load across all frames.
  - A div inserted later with a generic class (`ad-slot`, `#google_ads`) was hidden within 500 ms.
  - Procedural `remove-attr` on reddit applied within 400 ms.
- User origin (`WebCssOrigin::kUser`) so `display:none!important` beats the page's own `!important`.
- Blocked requests complete with `should_collapse_initiator = true`, as uBO's default does. Blink collapses the
  `<img>`, and content collapses a blocked sub-frame navigation.
  - CNN with Bone: 0 visible empty ad-like boxes, 37 hidden.
  - CNN without ad block: 8 empty slots.
- `kBoneCosmeticFiltering` (`BASE_FEATURE`, enabled) turns off the renderer side (stylesheets, scriptlets,
  isolated world) and the binder, but not network blocking. For bisecting and before/after measurements:
  `--disable-features=BoneCosmeticFiltering`.
