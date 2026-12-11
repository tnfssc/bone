/* Copyright (c) 2023 The Brave Authors. All rights reserved.
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this file,
 * You can obtain one at https://mozilla.org/MPL/2.0/. */

// Lifted from brave-core components/brave_shields/core/common/adblock/rs/src/filter_set.rs
// @ 63e2f70a1f557fc7afde0e77f793bcfef5385223. Bone added
// `add_filter_list_with_options` (network-only parsing).

use adblock::{
    lists::{ParseOptions, RuleTypes},
    resources::PermissionMask,
    FilterSet as InnerFilterSet,
};
use cxx::CxxVector;

use crate::ffi::{AddFilterListResult, AddedFiltersRecord};
use crate::result::InternalError;

pub struct FilterSet {
    pub(crate) inner: InnerFilterSet,
}

impl Default for Box<FilterSet> {
    fn default() -> Self {
        new_filter_set(false)
    }
}

pub fn new_filter_set(debug: bool) -> Box<FilterSet> {
    Box::new(FilterSet { inner: InnerFilterSet::new(debug) })
}

impl FilterSet {
    pub fn add_filter_list(&mut self, rules: &CxxVector<u8>) -> AddFilterListResult {
        self.add_filter_list_with_permissions(rules, 0)
    }

    pub fn add_filter_list_with_permissions(
        &mut self,
        rules: &CxxVector<u8>,
        permission_mask: u8,
    ) -> AddFilterListResult {
        self.add_filter_list_with_options(rules, permission_mask, false)
    }

    pub fn add_filter_list_with_options(
        &mut self,
        rules: &CxxVector<u8>,
        permission_mask: u8,
        network_only: bool,
    ) -> AddFilterListResult {
        || -> Result<AddedFiltersRecord, InternalError> {
            Ok(self
                .inner
                .add_filter_list(
                    std::str::from_utf8(rules.as_slice())?.to_string(),
                    ParseOptions {
                        permissions: PermissionMask::from_bits(permission_mask),
                        rule_types: if network_only {
                            RuleTypes::NetworkOnly
                        } else {
                            RuleTypes::All
                        },
                        ..Default::default()
                    },
                )
                .into())
        }()
        .into()
    }
}
