/* Copyright (c) 2023 The Brave Authors. All rights reserved.
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this file,
 * You can obtain one at https://mozilla.org/MPL/2.0/. */

// Lifted from brave-core components/brave_shields/core/common/adblock/rs/src/engine.rs
// @ 63e2f70a1f557fc7afde0e77f793bcfef5385223, trimmed by Bone: no debug source
// titles, shared resource storage, regex admin, list metadata or iOS
// conversion; `use_resources` added.

use std::collections::HashSet;
use std::str::Utf8Error;

use adblock::url_parser::ResolvesDomain;
use adblock::Engine as InnerEngine;
use cxx::{let_cxx_string, CxxString, CxxVector};

use crate::convert::to_blocker_result;
use crate::ffi::{resolve_domain_position, BlockerResult, BoxEngineResult, VecStringResult};
use crate::filter_set::FilterSet;
use crate::result::InternalError;

pub struct Engine {
    engine: InnerEngine,
}

impl Default for Box<Engine> {
    fn default() -> Self {
        new_engine()
    }
}

pub fn new_engine() -> Box<Engine> {
    Box::new(Engine { engine: InnerEngine::default() })
}

/// Creates a new engine with rules from a given filter set.
pub fn engine_from_filter_set(filter_set: Box<FilterSet>) -> BoxEngineResult {
    || -> Result<Box<Engine>, InternalError> {
        Ok(Box::new(Engine { engine: InnerEngine::new_with_filter_set(filter_set.inner) }))
    }()
    .into()
}

struct DomainResolver;

impl ResolvesDomain for DomainResolver {
    fn get_host_domain(&self, host: &str) -> (usize, usize) {
        let_cxx_string!(host_cxx_string = host);
        let position = resolve_domain_position(&host_cxx_string);
        (position.start as usize, position.end as usize)
    }
}

pub fn set_domain_resolver() -> bool {
    adblock::url_parser::set_domain_resolver(Box::new(DomainResolver)).is_ok()
}

fn convert_cxx_string_vector_to_string_collection<C>(
    value: &CxxVector<CxxString>,
) -> Result<C, Utf8Error>
where
    C: FromIterator<String>,
{
    value.iter().map(|s| s.to_str().map(|t| t.to_string())).collect()
}

impl Engine {
    pub fn matches(
        &self,
        url: &CxxString,
        hostname: &CxxString,
        initiator_hostname: &CxxString,
        request_type: &CxxString,
        third_party_request: bool,
        method: &CxxString,
        previously_matched_rule: bool,
        force_check_exceptions: bool,
    ) -> BlockerResult {
        // The following strings are guaranteed to be
        // UTF-8, so unwrapping directly should be okay.
        let result = self.engine.check_network_request_subset(
            &adblock::request::Request::preparsed(
                url.to_str().unwrap(),
                hostname.to_str().unwrap(),
                initiator_hostname.to_str().unwrap(),
                request_type.to_str().unwrap(),
                third_party_request,
                method.to_str().unwrap_or_default(),
            ),
            previously_matched_rule,
            force_check_exceptions,
        );
        to_blocker_result(result)
    }

    /// A 0-length vector will be returned if there was any issue during
    /// serialization. Be sure to handle that case.
    pub fn serialize(&self) -> Vec<u8> {
        self.engine.serialize()
    }

    pub fn deserialize(&mut self, serialized: &CxxVector<u8>) -> bool {
        self.engine.deserialize(serialized.as_slice()).is_ok()
    }

    /// Bone: loads resources directly (Brave shares a `BraveCoreResourceStorage`
    /// between its engines; Bone has one engine).
    pub fn use_resources(&mut self, resources_json: &CxxVector<u8>) -> bool {
        match serde_json::from_slice::<Vec<adblock::resources::Resource>>(
            resources_json.as_slice(),
        ) {
            Ok(resources) => {
                self.engine.use_resources(resources);
                true
            }
            Err(_) => false,
        }
    }

    pub fn url_cosmetic_resources(&self, url: &CxxString) -> String {
        let resources = self.engine.url_cosmetic_resources(url.to_str().unwrap());
        serde_json::to_string(&resources).unwrap()
    }

    pub fn hidden_class_id_selectors(
        &self,
        classes: &CxxVector<CxxString>,
        ids: &CxxVector<CxxString>,
        exceptions: &CxxVector<CxxString>,
    ) -> VecStringResult {
        || -> Result<Vec<String>, InternalError> {
            let classes: Vec<String> = convert_cxx_string_vector_to_string_collection(classes)?;
            let ids: Vec<String> = convert_cxx_string_vector_to_string_collection(ids)?;
            let exceptions: HashSet<String> =
                convert_cxx_string_vector_to_string_collection(exceptions)?;
            Ok(self.engine.hidden_class_id_selectors(&classes, &ids, &exceptions))
        }()
        .into()
    }
}
