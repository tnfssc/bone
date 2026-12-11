---
name: Brave Search endpoints and terms
description: URL templates for Brave Search as default engine, and the open risk on the suggest endpoint (researched 2026-12-09)
---

- Search: `https://search.brave.com/search?q={searchTerms}` (Brave appends `&source=android`).
- Suggest: `https://search.brave.com/api/suggest?q={searchTerms}` (Brave adds `&rich=true&rich_verticals=true`).
  Ladybird calls it unauthenticated. Upstream Chromium M159 ships the same rich URL and parser; see
  `brave-default-patch.md`.
  Source: https://github.com/brave/brave-core/blob/master/components/search_engines/brave_prepopulated_engines.cc

Open risk: no published permission or rate limit for third-party browsers on the suggest endpoint. Sanctioned
path is the paid Autosuggest API (`api.search.brave.com/res/v1/suggest/search`, `X-Subscription-Token`,
$5 per 10k requests, meant to be called from a backend).
https://api-dashboard.search.brave.com/documentation/services/suggest

API pricing: Search $5 per 1k requests; Answers $4 per 1k + $5 per million tokens; $5 monthly credit; free tier
ended February 2026.

Not found: any partner, affiliate or revenue-share programme for browsers defaulting to Brave Search. Ask Brave.
