/* Copyright (c) 2023 The Brave Authors. All rights reserved.
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this file,
 * You can obtain one at https://mozilla.org/MPL/2.0/. */

// Lifted from brave-core components/brave_shields/core/common/adblock/rs/src/lib.rs
// @ 63e2f70a1f557fc7afde0e77f793bcfef5385223, trimmed by Bone (see ../README.md):
// no shared resource storage, debug info, regex admin or iOS content blocking;
// BlockerResult without the debug FilterRuleInfo; `add_filter_list_with_options`
// added so stage 1 can parse network rules only; `use_resources` (one engine,
// so resources are loaded straight into it instead of a shared storage).

//! This crate provides a cxx-based FFI for the
//! [adblock-rust](https://github.com/brave/adblock-rust) library.

mod convert;
mod engine;
mod filter_set;
mod result;

use engine::*;
use filter_set::*;

#[allow(unsafe_op_in_unsafe_fn)]
#[cxx::bridge(namespace = adblock)]
mod ffi {
    extern "Rust" {
        type FilterSet;
        fn new_filter_set(debug: bool) -> Box<FilterSet>;
        fn add_filter_list(&mut self, rules: &CxxVector<u8>) -> AddFilterListResult;
        fn add_filter_list_with_permissions(
            &mut self,
            rules: &CxxVector<u8>,
            permission_mask: u8,
        ) -> AddFilterListResult;
        /// Bone: like `add_filter_list_with_permissions`, optionally keeping
        /// network rules only (cosmetic rules are dropped at parse time).
        fn add_filter_list_with_options(
            &mut self,
            rules: &CxxVector<u8>,
            permission_mask: u8,
            network_only: bool,
        ) -> AddFilterListResult;
    }
    extern "Rust" {
        type Engine;
        /// Creates a new engine with no rules.
        fn new_engine() -> Box<Engine>;
        /// Creates a new engine with rules from a given filter set.
        fn engine_from_filter_set(filter_set: Box<FilterSet>) -> BoxEngineResult;

        /// Configures the adblock domain resolver to the call
        /// `resolve_domain_position` implemented in adblock_domain_resolver.cc.
        fn set_domain_resolver() -> bool;

        /// Checks if a given request should be blocked and returns an
        /// evaluation result struct with information on a matching rule
        /// and actions.
        fn matches(
            &self,
            url: &CxxString,
            hostname: &CxxString,
            initiator_hostname: &CxxString,
            request_type: &CxxString,
            third_party_request: bool,
            method: &CxxString,
            previously_matched_rule: bool,
            force_check_exceptions: bool,
        ) -> BlockerResult;
        pub fn serialize(&self) -> Vec<u8>;
        /// Deserializes and loads a binary-serialized Engine.
        fn deserialize(&mut self, serialized: &CxxVector<u8>) -> bool;
        /// Bone: replaces the engine's scriptlet and redirect resources with
        /// those in `resources_json` (adblock-rust's `Vec<Resource>` JSON).
        /// Returns false, keeping the old ones, if it does not parse.
        fn use_resources(&mut self, resources_json: &CxxVector<u8>) -> bool;
        /// Returns JSON-serialized cosmetic filter resources for a given url.
        fn url_cosmetic_resources(&self, url: &CxxString) -> String;

        /// Returns list of CSS selectors that require a generic CSS hide rule,
        /// from a given set of classes, ids and exceptions.
        fn hidden_class_id_selectors(
            &self,
            classes: &CxxVector<CxxString>,
            ids: &CxxVector<CxxString>,
            exceptions: &CxxVector<CxxString>,
        ) -> VecStringResult;
    }

    unsafe extern "C++" {
        include!("bone/third_party/brave/adblock_resolver/adblock_domain_resolver.h");

        /// Wrapper function for
        /// net::registry_controlled_domains::GetDomainAndRegistry
        /// implemented in Chromium.
        fn resolve_domain_position(host: &CxxString) -> DomainPosition;
    }

    struct DomainPosition {
        start: u32,
        end: u32,
    }

    struct BlockerResult {
        matched: bool,
        important: bool,
        has_exception: bool,
        redirect: OptionalString,
        rewritten_url: OptionalString,
    }

    #[derive(Default)]
    struct FilterListMetadata {
        homepage: OptionalString,
        title: OptionalString,
        expires_hours: OptionalU16,
    }

    #[derive(Default)]
    struct AddedFiltersRecord {
        source_index: usize,
        metadata: FilterListMetadata,
    }

    enum ResultKind {
        Success,
        JsonError,
        Utf8Error,
        AdblockError,
    }

    // The following structs are not generic because generic type parameters are
    // not yet supported in cxx.
    // Created custom Result structs because cxx auto converts Result<T> to
    // std::exception, and exceptions are not allowed in Chromium.

    struct VecStringResult {
        value: Vec<String>,
        result_kind: ResultKind,
        error_message: String,
    }

    struct BoxEngineResult {
        value: Box<Engine>,
        result_kind: ResultKind,
        error_message: String,
    }

    struct AddFilterListResult {
        value: AddedFiltersRecord,
        result_kind: ResultKind,
        error_message: String,
    }

    // Created custom Option struct because automatic conversion of Option<T>
    // is not yet supported in cxx.
    #[derive(Default)]
    struct OptionalString {
        has_value: bool,
        value: String,
    }

    #[derive(Default)]
    struct OptionalU16 {
        has_value: bool,
        value: u16,
    }
}
