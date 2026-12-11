---
name: Filter lists are fetched over HTTPS only, redirects included
description: Why ListUpdater refuses a non-HTTPS URL or redirect and how (redirect callback deletes the loader), the build-time check in make_lists.py, the dev-server exception, and the per-round unreachable-host skip (review 2 items S1 and 9.1, decided 2026-12-10 by an agent while the owner was away)
---

Decided 2026-12-10 by the agent fixing review 2; the owner was away. Code: `list_updater.cc` `Allowed`,
`OnRedirect`, `StartRequest`; `data/make_lists.py`.

Why: 21 of the 24 updatable lists are trusted (`decision-trusted-scriptlets-per-list.md`), so their rules can run
uBO `trusted-*` scriptlets in every page. TLS to the list host is the only integrity they have
(`decision-list-updates-from-source.md`), so a list must never arrive over plain HTTP. `SimpleURLLoader` follows
redirects by default, and before this nothing stopped an HTTPS URL redirecting to `http://` (a CDN or Pages
misconfiguration, a moved repository); that response would be open to anyone on the path.

What it does:
- Every URL a list is fetched from, first or redirect target, must be `https:`. Dev builds with
  `--bone-adblock-list-server` also allow that server's own origin (plain HTTP on the emulator); official builds
  compile the switch out, so there it is HTTPS only.
- Redirects are checked in `SetOnRedirectCallback`; refusing one deletes the loader (the documented way to cancel,
  no completion callback follows) and posts `TryNextUrl("redirected to http:")`, so the next URL is tried and the
  copy in use stays.
- `make_lists.py` fails the build if a `lists.json` `update_urls` entry is not `https://`.

Also in this change (review item 9.1): a URL that fails with no response at all (DNS, connect, timeout: no
headers) marks its host unreachable for the rest of the round; the remaining lists on that host fail at once
("host did not answer this round") instead of each waiting for the 60 s timeout. On a Wi-Fi with no internet
behind it, a round of 24 lists now costs one timeout per host (four hosts) instead of up to 24-48 minutes of
requests. A blocked host does not hold up lists on other hosts. Those lists count the failure and back off as
usual; content errors and HTTP statuses do not mark a host.
