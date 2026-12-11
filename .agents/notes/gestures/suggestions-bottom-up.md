---
name: Omnibox suggestions bottom-up via a model rewrite
description: How Bone puts the best match directly above the bottom bar (reverse layout plus per-item property rewrite in BoneSuggestions) instead of patching the four omnibox decoration/binder files, and what to re-check
---

Decided 2026-12-10; supersedes "suggestions keep upstream's top-down order" in `bottom-bar-status.md`.

Search order of options: no upstream flag reverses the list (the bottom-bar path only anchors the container above the bar). So: a //bone helper, `src/android/java/src/org/chromium/bone/BoneSuggestions.java`, installed by one call in `AutocompleteCoordinator.whenLoaded()` and compiled into `//chrome/browser/ui/android/omnibox:java` (one BUILD.gn line; a separate //bone target would be a dependency cycle because omnibox calls it).

What it does while `isToolbarBottomAnchored()`:

- `LinearLayoutManager.setReverseLayout(true)` and `Gravity.BOTTOM` on the dropdown's FrameLayout params (the list is `wrap_content` in a container as tall as the space above the bar; without gravity a short list stayed at the top).
- Rewrites per-item model keys after each list change, because upstream's decorations draw "above this item"/"below this item" in screen terms: `BG_POSITIONAL_MODE` TOP/BOTTOM swapped, `SHOW_DIVIDER` moved one item, `HEADER_TITLE` on the group's last item, `GROUP_SEPARATOR_TYPE` moved to the item above the gap. Originals are kept in a WeakHashMap so the rewrite is idempotent and reversible.

Why not edit the four files (BaseSuggestionViewBinder, DropdownItemViewInfoListBuilder, HeaderDecoration, GroupSeparatorDecoration): each would need a "reversed" branch, four patches that conflict with every omnibox refactor; the model keys are a narrower, typed contract (compile error if a key is removed).

Keyboard: upstream hides it when the list scrolls and brings it back on an overscroll at the list's start
(`OmniboxSuggestionsDropdown.onScrolled`-side check `resultingDeltaY > requestedDeltaY`). In reverse layout the start
is the bottom, so that check fired at the wrong end: pulling further into older suggestions brought the keyboard back
(Gemini review item 11, real, read in source). Fix (2026-12-10): a one-line hook in that file asks
`BoneSuggestions.scrolledToStart(reversed, resulting, requested)`, which flips the comparison when reversed. Seen on
emulator: finger down on the list hides the keyboard and the list drops; finger up at the bottom end brings it back.
The owner may still prefer the old direction (finger up hides it, matching upstream's finger direction rather than
upstream's list end); it is one comparison.

Not yet seen on the device: headers and gaps between groups (fresh profile has no grouped zero-suggest). Re-check after a rebase that the decorations still read those keys.
