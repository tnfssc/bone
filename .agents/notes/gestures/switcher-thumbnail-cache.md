---
name: Card switcher needs four thumbnail slots; phones get two
description: TabContentManager keeps full-size thumbnails for only default_thumbnail_cache_size ids (2 on phones) and DCHECKs on any other; Bone raises it to 4 with --thumbnails and the switcher never draws an unregistered card's content
---

Found 2026-12-10 when the switcher crashed with 24 tabs: `tab_content_manager.cc` DCHECK
"Missing 26 in static_layer_cache_. Call UpdateVisibleIds before using a static layer."

Read in source (159.0.8154.58):

- `ContentLayer::SetProperties` asks `TabContentManager::GetStaticLayer(id)` for every card whose live layer is not
  drawing, which DCHECKs unless the id came in the last `UpdateVisibleIds` call.
- `TabContentManager.updateVisibleIds` (Java) cuts the list to `mFullResThumbnailsMaxSize`, which is
  `R.integer.default_thumbnail_cache_size` (2 in `chrome/browser/tab_ui/android/java/res/values/values.xml`) unless
  the `--thumbnails=N` switch (`ChromeSwitches.THUMBNAILS`) overrides it.
- The native `ThumbnailCache::UpdateVisibleIds` early-outs only when the list is unchanged **and every id in it is
  already cached** (`!cache_.Get(id)` forces a rebuild, `thumbnail_cache.cc` ~line 250). The live card's id has no
  cached thumbnail, so a list that names it rebuilt the read queue on every frame. (Corrected 2026-12-10; an earlier
  version of this note said the call was cheap every frame.)

The switcher shows up to three cards at once (centre and two slivers) and wants the next one loaded. So:

- `BoneInitHook` appends `--thumbnails=4` unless the command line already sets it (configuration, no patch). Cost:
  two more full-size thumbnails in memory. The Hub and StaticLayout ask for one id, so nothing else changes.
- `BoneSwitcherLayout.updateSceneLayer` works out the ids every frame, drawn cards nearest the centre first, then
  neighbours, cut to the same slot count (read the way TabContentManager reads it), and sends them only when the
  list or the primary id changed (`mSentVisibleIds`, reset in `show()` because StaticLayout replaces the list while
  it is active; it is guarded by `isActive()`, so nothing replaces it while the switcher shows). A drawn card past the cut gets
  `hasContent = false` and shows only its colour, so a smaller cache (a user `--thumbnails=2`) degrades instead of
  crashing.
- The primary id passed with the list is never loaded (assumed live), so it is the live card's id or none.

Seen on the emulator: with 24 tabs, fast flings both ways and repeated closes, no crash and content on every visible
card (`.tmp/shots/switcher2/stress.mp4`).
