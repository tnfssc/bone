---
name: Trusted scriptlets only for uBO's, Brave's and Bone's lists
description: Why EasyList, EasyPrivacy and URLhaus are parsed without uBO's trusted-* scriptlet permission now that lists come from the network (decided 2026-12-10 by the stage 4 agent, owner away)
---

Decided 2026-12-10 with the list updater; the owner was away.

Until stage 4 every bundled list was parsed with permission mask 1, so any of them could use uBO's `trusted-*`
scriptlets (rewrite responses, set cookies, ...), as Brave does for its default lists. With lists fetched from five
hosts on the device, a compromised host could push such rules to every user.

Now `lists.json` `"trusted": false` marks EasyList, EasyPrivacy and URLhaus; `engine_loader.cc` adds trusted and
untrusted lists as two `add_filter_list` calls, mask 1 and mask 0. This is uBO's own rule: it trusts only its own
uAssets lists (and the user's). Brave's and Bone's lists stay trusted (Brave unbreak and specific use 13 `trusted-`
rules).

Cost today: none. On the bundled copies EasyList has 0 `+js()` rules, EasyPrivacy 40 and none `trusted-`, URLhaus
none [host grep, 2026-12-10]. adblock-tester stayed 96/100 [device].

A compromised uAssets or Brave host can still push trusted scriptlets; only TLS to that host guards it (see
decision-list-updates-from-source.md).
