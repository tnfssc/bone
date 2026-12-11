---
name: Hide selectors inserted without adblock-rust's css-validation
description: Bone keeps adblock-rust's css-validation feature off and instead drops any selector or style containing braces before building user stylesheets (decided 2026-12-09)
---

- Brave turns on `css-validation`. It adds about 17 crates (cssparser, selectors, servo_arc, phf, ...) to Bone's
  hand-vendored Rust set.
- Bone builds one stylesheet string per document (`sel{display:none!important}` per selector). One invalid selector
  only drops its own rule, because the CSS parser recovers per rule.
- The real risk is a selector or style with `{`/`}` escaping its rule. `IsSafeCss` in `cosmetic_filters_host.cc`
  drops those, as does `content_cosmetic.js` for procedural `style` actions.
- Procedural filters whose only operator is a plain selector with a `style` action go into the stylesheet. The
  others (`:has-text`, `:upward`, `:remove`, `remove-attr`, ...) go to Brave's `procedural_filters.ts` in the
  isolated world.
- Revisit if lists start relying on adblock-rust's validation to drop bad rules (watch for broken pages from
  odd selectors).
