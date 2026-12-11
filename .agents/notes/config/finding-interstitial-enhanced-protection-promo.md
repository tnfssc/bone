---
name: Cert interstitial promoted "Chrome's highest level of security"
description: SSLBlockingPageBase showed the Enhanced Safe Browsing promo with no config switch; one changed line in ssl_blocking_page_base.cc turns it off
---

2026-12-10.

- [seen] Certificate error page said "Turn on enhanced protection to get Chrome's highest level of security".
  Bone has no Safe Browsing service to promote, and Settings already hides it.
- [read] `SSLBlockingPageBase::ShouldShowEnhancedProtectionMessage` has no pref, feature or GN switch to turn the
  promo off. Patch: initialise `can_show_enhanced_protection_message_(false)` (component file, so no `//bone` call).
  An early `return false;` was rejected: it trips `-Wunreachable-code`.
- [seen] After the patch the cert page has no promo.
