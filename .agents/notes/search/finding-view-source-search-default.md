---
name: Typed view-source URLs run a search (upstream ranking, not Bone)
description: Why typing view-source:https://... in Bone's search box loads a Brave search instead of the source view; traced to upstream's AutocompleteController default-match choice, not BoneOmnibox or a Bone default (2026-12-10)
---

Seen on emulator-5554, dev-x64 build of 2026-12-10: typing `view-source:example.com` or
`view-source:http://example.com/` and pressing Enter loads `search.brave.com/search?q=view-source...`.

Traced (2026-12-10):

- **Not Bone's routing [read].** `BoneOmnibox.route` only sets `openInNewTab` on the params it is given
  (url and transition untouched); `BoneSuggestions` only rewrites list decorations, after the result exists.
  No Bone feature or pref default touches omnibox classification or ranking (`BoneDefaults`,
  `bone_pref_defaults.cc`).
- **The native result already has the search first [seen].** chrome://omnibox (enable internal debug pages in
  chrome://chrome-urls first; reached via DevTools `Page.navigate`, external intents can't open chrome://) for
  `view-source:http://example.com/`: HistoryURL `url-what-you-typed` relevance 1203, Search
  `search-what-you-typed` relevance 850, and the result lists the search first, i.e. the URL match is not
  allowed to be the default match. Upstream's classifier calls the input a URL
  (`ChromeAutocompleteSchemeClassifier::GetInputTypeForScheme` returns URL for view-source [read]).
- Where upstream drops the URL match's default eligibility was not traced further [not traced]. Not checked
  whether the same happens with Google as the default engine.

Left alone as upstream's. Workaround: none in the omnibox; the menu has no "View source" on Android either.
