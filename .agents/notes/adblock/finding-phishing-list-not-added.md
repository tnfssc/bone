---
name: Phishing list (malware-filter) not added
description: Why Bone's top-level block covers malware hosts from ubo-badware and URLhaus but adds no dedicated phishing list yet (licence chain, no Brave mirror); what adding one would take
---

Checked 2026-12-10 [read: the project's README and licence files, via web search].

- The obvious candidate, malware-filter's phishing-filter, is CC BY-SA 4.0 for the filter files, built from OpenPhish
  and PhishTank feeds whose terms say "free of charge" without a clear redistribution licence. CC BY-SA would bind
  the shipped list's attribution and share-alike; the upstream feed terms are the open question.
- It is not on Brave's list mirror, which every other bundled list comes from (`decision-stage1-list-set.md`), so it
  would need its own fetch and pinning in `scripts/fetch_filter_lists.py`.
- ubo-badware already carries some phishing hosts; URLhaus is malware distribution only.
- Adding one later: a lists.json entry with `"documents": true` (and `"network_only"` if it is host-only), licence
  recorded there, nothing else changes.
