---
name: Bump at the bar's left end during a sideways tab swipe was the hidden location bar's texture
description: The compositor's toolbar layer draws the url-bar nine-patch at the captured location-bar rect; Bone hides that field, so the rect must be empty
---

Found 2026-12-10 (owner leftover). Read in source: during a toolbar swipe the bar is drawn from a captured texture by
`toolbar_layer.cc`, which draws the `url_bar_background` nine-patch at `location_bar_content_rect` whenever its width
is non-zero. The rect comes from `ToolbarPhone.getLocationBarContentRect`. Bone hides the location bar (the bubble
replaces it) but the view still has a size, so a sliver of rounded field showed at the bar's left end.

Fix: one hook line in `ToolbarPhone.getLocationBarContentRect` returns an empty rect when `BoneBar.hidesLocationBar`.
Seen on emulator after: bar left end clean and bar still during a slow sideways swipe (`.tmp/reviewfix1/bump1-left.png`).
The before state was not captured this pass.
