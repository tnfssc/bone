// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

// Bone's cosmetic filtering page script. Runs in an isolated world at
// document start, once per document, as `(<this file>)(config)` from
// cosmetic_filter_agent.cc; `bone_cf` is that file's native bridge:
//   bone_cf.queryClassIds(classes, ids): asks the browser for the generic
//       hide rules these class names and ids trigger; the agent inserts the
//       answer as a user stylesheet (one request in flight per frame, the
//       rest batched behind it).
//   bone_cf.injectStylesheet(css): inserts a user stylesheet.
// config: {generichide: bool, procedural: [adblock-rust procedural filter]
//          | null}.
//
// Site-specific rules and generic rules that are not keyed by class or id are
// already in a stylesheet inserted before this runs. This script adds:
//   - generic class/id rules (EasyList's `##.ad-banner` and friends): every
//     class and id in the document, and in every node added later, is sent
//     once. The MutationObserver callback runs before the next paint, and the
//     answer usually arrives before the paint after that, so most inserted ad
//     slots never show; uBO and Brave work the same way;
//   - procedural filters (`:has-text()`, `:upward()`, `:remove()`, ...),
//     evaluated at start, at DOMContentLoaded and after DOM changes
//     (throttled), with Brave's procedural_filters.ts below.
//
// Hides everything a rule matches, first party included (uBO semantics, as
// for network rules).
(function(config) {
'use strict';

const native = bone_cf;

/* BONE_PROCEDURAL_FILTERS */

const genericEnabled = !config.generichide;

// Generic class/id rules.
// A page that mints names without end (generated class names, ids per item)
// is followed up to this many of each, then no further: the sets would grow
// for the page's lifetime, and no generic rule names a random name anyway.
const maxSeen = 20000;
// Names longer than this are no rule's names.
const maxNameLength = 256;
// Names sent per message; the browser takes up to 1000 of each.
const maxBatch = 1000;
const seenClasses = new Set();
const seenIds = new Set();
let newClasses = [];
let newIds = [];

const noteElement = (element) => {
  const id = element.id;
  if (id && id.length <= maxNameLength && !seenIds.has(id) &&
      seenIds.size < maxSeen) {
    seenIds.add(id);
    newIds.push(id);
  }
  const classList = element.classList;
  if (classList === undefined) {
    return;
  }
  for (let i = 0; i < classList.length; i++) {
    const name = classList[i];
    if (name.length <= maxNameLength && !seenClasses.has(name) &&
        seenClasses.size < maxSeen) {
      seenClasses.add(name);
      newClasses.push(name);
    }
  }
};

const noteTree = (element) => {
  noteElement(element);
  if (element.firstElementChild !== null) {
    for (const child of element.querySelectorAll('[id],[class]')) {
      noteElement(child);
    }
  }
};

const flushClassIds = () => {
  if (newClasses.length === 0 && newIds.length === 0) {
    return;
  }
  for (let i = 0; i < Math.max(newClasses.length, newIds.length);
       i += maxBatch) {
    native.queryClassIds(newClasses.slice(i, i + maxBatch),
                         newIds.slice(i, i + maxBatch));
  }
  newClasses = [];
  newIds = [];
};

// Procedural filters.
const proceduralFilters = [];
for (const filter of config.procedural || []) {
  try {
    proceduralFilters.push({
      selector: compileProceduralSelector(filter.selector),
      action: filter.action || null,
    });
  } catch (e) {
    // An operator this version does not know; skip the filter.
  }
}

const randomName = () =>
    'bone' + Math.floor(Math.random() * 2 ** 40).toString(36);
const styleAttributes = new Map();
const styleAttribute = (declarations) => {
  let name = styleAttributes.get(declarations);
  if (name === undefined) {
    name = randomName();
    styleAttributes.set(declarations, name);
    native.injectStylesheet(`[${name}]{${declarations}}`);
  }
  return name;
};

const applyAction = (element, action) => {
  if (action === null) {
    element.setAttribute(styleAttribute('display:none!important'), '');
    return;
  }
  switch (action.type) {
    case 'style':
      if (!/[{}]/.test(action.arg)) {
        element.setAttribute(styleAttribute(action.arg), '');
      }
      break;
    case 'remove':
      element.remove();
      break;
    case 'remove-attr':
      element.removeAttribute(action.arg);
      break;
    case 'remove-class':
      // classList.remove() is a mutation even when the class is absent.
      if (element.classList.contains(action.arg)) {
        element.classList.remove(action.arg);
      }
      break;
  }
};

const runProcedural = () => {
  for (const filter of proceduralFilters) {
    try {
      for (const element of applyCompiledSelector(filter.selector)) {
        applyAction(element, filter.action);
      }
    } catch (e) {
      // A selector the page's DOM made throw; the others still run.
    }
  }
};

const proceduralDelayMs = 50;
let proceduralTimer;
const scheduleProcedural = () => {
  if (proceduralTimer === undefined) {
    proceduralTimer = setTimeout(() => {
      proceduralTimer = undefined;
      runProcedural();
    }, proceduralDelayMs);
  }
};

const onMutations = (records) => {
  let changed = false;
  for (const record of records) {
    if (record.type === 'attributes') {
      if (genericEnabled) {
        noteElement(record.target);
      }
      changed = true;
      continue;
    }
    for (const node of record.addedNodes) {
      if (node.nodeType === Node.ELEMENT_NODE) {
        if (genericEnabled) {
          noteTree(node);
        }
        changed = true;
      }
    }
  }
  if (genericEnabled) {
    flushClassIds();
  }
  if (changed && proceduralFilters.length !== 0) {
    scheduleProcedural();
  }
};

new MutationObserver(onMutations).observe(document, {
  childList: true,
  subtree: true,
  attributes: true,
  attributeFilter: ['id', 'class'],
});

if (document.documentElement !== null) {
  if (genericEnabled) {
    noteTree(document.documentElement);
    flushClassIds();
  }
}
if (proceduralFilters.length !== 0) {
  runProcedural();
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', runProcedural, {once: true});
  }
}
})
