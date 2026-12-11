// Copyright 2026 The Bone Authors
// Use of this source code is governed by the MIT license that can be found in
// the LICENSE file.

// Build step: scriptlet and redirect resources -> one brotli-compressed APK
// asset (adblock-rust's resources JSON, read by bone/adblock/adblock_service.cc
// and given to Engine::use_resources).
//
// Assembles what Brave's brave-core-crx-packager puts in its resources.json
// (lib/adBlockRustUtils.js generateResources), from the files committed under
// resources/ (scripts/fetch_filter_lists.py), in the same order:
//   1. uBO's redirect resources: every entry of src/js/redirect-resources.js
//      without `params`, read from src/web_accessible_resources (adblock-rust's
//      resource_assembler rules: mime from the extension, text with \r
//      dropped), minus google-ima-dai.js as Brave does;
//   2. brave/adblock-resources dist/resources.json as is;
//   3. uBO's builtin scriptlets (src/js/resources/scriptlets.js, imported as
//      an ES module, `fn.toString()`), with `requiresTrust` ones marked with
//      permission bit 0 (Brave's bit for uBO's trusted scriptlets).
// Every file is checked against the sha256 in resources.json first.
//
// Usage: node make_resources.mjs --manifest resources.json --work <dir>
//            --output <asset>
// Output: <8-byte little-endian uncompressed size><brotli stream>.

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import url from 'node:url';
import zlib from 'node:zlib';

function arg(name) {
  const i = process.argv.indexOf(name);
  if (i < 0 || i + 1 >= process.argv.length) {
    throw new Error(`missing ${name}`);
  }
  return process.argv[i + 1];
}

const manifestPath = arg('--manifest');
const workDir = arg('--work');
const output = arg('--output');
const root = path.join(path.dirname(manifestPath), 'resources');
const manifest = JSON.parse(fs.readFileSync(manifestPath, 'utf8'));

// Checks every pinned file and returns the source's directory.
function checkedSource(id) {
  const source = manifest.sources.find((s) => s.id === id);
  const dir = path.join(root, id);
  for (const {path: file, sha256} of source.files) {
    const data = fs.readFileSync(path.join(dir, file));
    const actual = crypto.createHash('sha256').update(data).digest('hex');
    if (actual !== sha256) {
      throw new Error(`${id}/${file}: sha256 ${actual}, expected ${sha256}`);
    }
  }
  return dir;
}

const ubo = checkedSource('ubo');
const brave = checkedSource('brave');

// uBO's modules are ES modules without a package.json saying so; import
// copies from a directory that has one.
fs.rmSync(workDir, {recursive: true, force: true});
fs.mkdirSync(workDir, {recursive: true});
fs.writeFileSync(path.join(workDir, 'package.json'), '{"type":"module"}\n');
fs.cpSync(path.join(ubo, 'src/js/resources'), path.join(workDir, 'resources'),
          {recursive: true});
// The scriptlet modules also import a few siblings from src/js/.
for (const file of manifest.sources.find((s) => s.id === 'ubo').fixed_files) {
  if (file.startsWith('src/js/')) {
    fs.copyFileSync(path.join(ubo, file),
                    path.join(workDir, file.slice('src/js/'.length)));
  }
}
const importWork = (file) =>
    import(url.pathToFileURL(path.join(workDir, file)).href);

// adblock-rust MimeType::from_extension.
const MIME = {
  css: 'text/css',
  gif: 'image/gif',
  html: 'text/html',
  js: 'application/javascript',
  json: 'application/json',
  mp3: 'audio/mp3',
  mp4: 'video/mp4',
  png: 'image/png',
  txt: 'text/plain',
  xml: 'text/xml',
};
const TEXTUAL = new Set(['application/javascript', 'text/html', 'text/plain']);

const resources = [];

const redirects = (await importWork('redirect-resources.js')).default;
for (const [name, props] of redirects) {
  if (props.params !== undefined || name === 'google-ima-dai.js') {
    continue;
  }
  const dot = name.lastIndexOf('.');
  const mime = (dot >= 0 && MIME[name.slice(dot + 1)]) ||
      'application/octet-stream';
  let data = fs.readFileSync(path.join(ubo, 'src/web_accessible_resources', name));
  if (TEXTUAL.has(mime)) {
    data = Buffer.from(data.toString('utf8').replaceAll('\r', ''), 'utf8');
  }
  const alias = props.alias === undefined ? [] :
      Array.isArray(props.alias) ? props.alias : [props.alias];
  resources.push({
    name,
    aliases: alias,
    kind: {mime},
    content: data.toString('base64'),
  });
}

resources.push(...JSON.parse(
    fs.readFileSync(path.join(brave, 'dist/resources.json'), 'utf8')));

const {builtinScriptlets} = await importWork('resources/scriptlets.js');
const names = new Set(builtinScriptlets.map((s) => s.name));
for (const s of builtinScriptlets) {
  for (const dep of s.dependencies ?? []) {
    if (!names.has(dep)) {
      throw new Error(`uBO scriptlet ${s.name} is missing dependency ${dep}`);
    }
  }
  const resource = {
    name: s.name,
    aliases: s.aliases ?? [],
    kind: {mime: 'application/javascript'},
    content: Buffer.from(s.fn.toString()).toString('base64'),
    dependencies: s.dependencies ?? [],
  };
  if (s.requiresTrust) {
    resource.permission = 1;
  }
  resources.push(resource);
}

const json = Buffer.from(JSON.stringify(resources), 'utf8');
const compressed = zlib.brotliCompressSync(json, {
  params: {
    [zlib.constants.BROTLI_PARAM_QUALITY]: 11,
    [zlib.constants.BROTLI_PARAM_LGWIN]: 24,
    [zlib.constants.BROTLI_PARAM_SIZE_HINT]: json.length,
  },
});
const header = Buffer.alloc(8);
header.writeBigUInt64LE(BigInt(json.length));
fs.writeFileSync(output, Buffer.concat([header, compressed]));
if (process.argv.includes('--json-output')) {
  fs.writeFileSync(arg('--json-output'), json);
}
console.log(`${resources.length} resources, ${json.length} bytes JSON, ` +
            `${compressed.length} bytes brotli`);
