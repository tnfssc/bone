---
name: Arc Search baseline
description: What "as good as Arc mobile" means, gesture by gesture, and Arc's shutdown date (researched 2026-12-09)
---

Arc Search is sunset 2026-12-22; Android app leaves Play Store then. AI features and sync off since 2026-11-23.
Baseline is a frozen target. Sources: https://resources.arc.net/hc/en-us/articles/44412972248471,
https://techcrunch.com/2026/10/22/arc-browser-sunsets-december-22-as-the-browser-company-doubles-down-on-dia

Arc iOS was richer than Arc Android, so the bar to clear is Arc iOS.

Both platforms:
- Bottom bar, three buttons (tabs, + search, ^ menu), no URL while collapsed.
- Swipe bar left/right cycles tabs.
- Launch with keyboard up, cursor in search (toggleable).
- Long-press + for voice search.
- Auto-archive inactive tabs: 12h/1d/3d/7d/30d, default 1 day, searchable archive.
- Incognito hidden from switcher and history.

iOS only (or unverified on Android):
- Swipe anywhere on page for back/forward; swipe right on first page archives tab; opposite swipe undoes close.
- Carousel tab switcher, swipe up closes; flick up on tab button toggles last two tabs.
- Pinch to summarize, reader mode, link preview on long-press.
- Bar collapses on scroll; pull-to-refresh fires on release, cancellable.
- Ads, trackers, cookie banners blocked by default; share strips URL trackers.

Android specifics: recents-style tab cards with haptics, predictive back, 120Hz, Force Dark, per-host desktop mode.
No reader mode, flaky autofill.

Complaints to avoid: swipe-anywhere back fires by accident; swipe-to-archive confusing; hard to see all tabs on
Android; flick-up collides with home indicator.

Sources: https://arc.net/blog/arc-search-hidden-features, https://www.macstories.net/reviews/arc-search-for-iphone,
https://resources.arc.net/hc/en-us/articles/27306904379031-Arc-Search-for-Android-Release-Notes,
https://www.androidpolice.com/arc-search-browser-chrome-alternative

Arc Android engine is System WebView: confirmed first-hand 2026-12-09, see `arc-android-teardown.md`. That
teardown also contradicts two items above for Android 1.12.0: incognito tabs do show in the switcher, and no
predictive-back peek or in-content swipe back was seen.

Also study: Vivaldi Android bar swipes, Quiche (iOS), Ark (https://github.com/visiuun/ark-browser, open-source Arc
clone on GeckoView, noncommercial license).
