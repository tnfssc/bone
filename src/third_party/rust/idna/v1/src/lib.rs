// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

//! Bone's stand-in for the `idna` crate, with only the API adblock-rust uses
//! (`domain_to_ascii`, `domain_to_ascii_cow`, `AsciiDenyList::EMPTY`,
//! `Errors`). ASCII input is lowercased here; anything else goes through
//! Chromium's host canonicalizer (//url, ICU IDNA), so the browser has one IDN
//! implementation and no Unicode data tables are added. Brave does the same
//! with its own shim.

use std::borrow::Cow;

#[cxx::bridge(namespace = "bone::idna")]
mod ffi {
    unsafe extern "C++" {
        include!("bone/third_party/rust/idna/v1/idna_shim.h");

        /// Canonicalizes a non-ASCII host to its ASCII (punycode) form.
        /// Returns false if Chromium considers the host invalid.
        fn domain_to_ascii(domain: &[u8], out: &mut String) -> bool;
    }
}

/// Opaque error, like upstream `idna::Errors`.
#[derive(Debug, Default)]
pub struct Errors {}

impl std::fmt::Display for Errors {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        std::fmt::Debug::fmt(self, f)
    }
}

impl std::error::Error for Errors {}

/// Upstream's ASCII deny list. Only `EMPTY` is used (and supported): every
/// ASCII character is let through.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct AsciiDenyList {}

impl AsciiDenyList {
    pub const EMPTY: Self = Self {};
}

/// Converts a domain to its ASCII form, like upstream `idna::domain_to_ascii`.
pub fn domain_to_ascii(domain: &str) -> Result<String, Errors> {
    domain_to_ascii_cow(domain.as_bytes(), AsciiDenyList::EMPTY).map(|cow| cow.into_owned())
}

/// Like upstream `idna::domain_to_ascii_cow` with `AsciiDenyList::EMPTY`.
/// Unlike upstream, existing `xn--` labels are not re-validated.
pub fn domain_to_ascii_cow(
    domain: &[u8],
    _ascii_deny_list: AsciiDenyList,
) -> Result<Cow<'_, str>, Errors> {
    if domain.is_ascii() {
        // Valid UTF-8 because it is ASCII.
        let s = std::str::from_utf8(domain).map_err(|_| Errors {})?;
        if s.bytes().any(|b| b.is_ascii_uppercase()) {
            return Ok(Cow::Owned(s.to_ascii_lowercase()));
        }
        return Ok(Cow::Borrowed(s));
    }
    let mut out = String::new();
    if ffi::domain_to_ascii(domain, &mut out) && !out.is_empty() {
        Ok(Cow::Owned(out))
    } else {
        Err(Errors {})
    }
}
