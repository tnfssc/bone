/* Copyright (c) 2023 The Brave Authors. All rights reserved.
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this file,
 * You can obtain one at https://mozilla.org/MPL/2.0/. */

// Lifted from brave-core components/brave_shields/core/common/adblock/rs/src/convert.rs
// @ 63e2f70a1f557fc7afde0e77f793bcfef5385223, trimmed by Bone (no debug info,
// regex policy or FilterRuleInfo).

use crate::ffi::{
    AddedFiltersRecord, BlockerResult, FilterListMetadata, OptionalString, OptionalU16,
};
use adblock::blocker::BlockerResult as InnerBlockerResult;
use adblock::lists::{
    AddedFiltersRecord as InnerAddedFiltersRecord, ExpiresInterval,
    FilterListMetadata as InnerFilterListMetadata,
};

impl From<Option<String>> for OptionalString {
    fn from(value: Option<String>) -> Self {
        match value {
            None => Self { has_value: false, value: String::new() },
            Some(value) => Self { has_value: true, value },
        }
    }
}

impl From<Option<u16>> for OptionalU16 {
    fn from(value: Option<u16>) -> Self {
        match value {
            None => Self { has_value: false, value: 0 },
            Some(value) => Self { has_value: true, value },
        }
    }
}

pub fn to_blocker_result(result: InnerBlockerResult) -> BlockerResult {
    BlockerResult {
        matched: result.should_block(),
        important: result.important,
        has_exception: result.exception.is_some(),
        redirect: result.redirect.into(),
        rewritten_url: result.rewritten_url.into(),
    }
}

impl From<InnerFilterListMetadata> for FilterListMetadata {
    fn from(metadata: InnerFilterListMetadata) -> Self {
        let expires_hours = OptionalU16::from(metadata.expires.map(|interval| match interval {
            ExpiresInterval::Hours(hours) => hours,
            ExpiresInterval::Days(days) => days as u16 * 24,
        }));
        Self { homepage: metadata.homepage.into(), title: metadata.title.into(), expires_hours }
    }
}

impl From<InnerAddedFiltersRecord> for AddedFiltersRecord {
    fn from(record: InnerAddedFiltersRecord) -> Self {
        Self { source_index: record.source_index, metadata: record.metadata.into() }
    }
}
