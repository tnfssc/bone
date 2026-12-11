---
name: A rule naming a scriptlet Bone lacks is dropped, nothing else
description: What adblock-rust 0.13.6 does with `+js(name)` when the APK's resources have no such scriptlet, and why that makes list updates without resource updates safe (read in source and checked on the host, 2026-12-10)
---

Scriptlet resources are built into the APK (`make_resources.mjs`) and cannot be rebuilt on the device, so a list
downloaded later can name a scriptlet the APK does not have.

**[read]** `ResourceStorage::get_scriptlet_resources` (`adblock-0.13.6/src/resources/resource_storage.rs:275`)
builds each `+js()` injection with `get_scriptlet_resource`; an `Err` (`NoMatchingScriptlet`,
`InsufficientPermissions`, ...) is skipped with `if let Ok(..)`, and every other injection for the page is still
wrapped in its own `try { } catch`. A `$redirect=` naming an unknown resource leaves the request blocked without a
redirect (`blocker.rs:272`, "acceptable to pass no redirection").

**[host]** `.tmp/listupd1/hosttool scriptlet` with Bone's built `resources.json`: `example.com##+js(bone-nonexistent-
scriptlet, a)` alone gives an empty script; together with `example.com##+js(set, fooBone, 1)` the script is the
same 15789 bytes as `set` alone. No error, no other rule lost.

So the cost is bounded to that one rule: the site it targets behaves as if the rule were absent. Where a list
update *replaces* an old rule with one using a newer scriptlet, that site can be worse off than with the bundled
list until the next APK. That is the price of the decision in decision-list-updates-from-source.md; the remedy is
shipping APKs often, not blocking list updates.
