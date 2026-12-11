---
name: List validators can only reach SetHeader's CHECK through state.json
description: Whether an ETag/Last-Modified a list server sends can crash the browser via net::HttpRequestHeaders::SetHeader's release CHECK (no: every wire parser strips or refuses CR/LF/NUL), and why the updater checks them anyway (review 2 item C1, 2026-12-10)
---

[read, Chromium 159] `HttpRequestHeaders::SetHeader` does `CHECK(HttpUtil::IsValidHeaderValue(value))` in release
builds (`net/http/http_request_headers.cc:117`; the check is "no NUL, CR or LF", `http_util.cc:515`). The updater
sends a list's saved `ETag` and `Last-Modified` back as `If-None-Match` / `If-Modified-Since`.

A server cannot get such bytes into those values:
- HTTP/1.1: `HttpUtil::AssembleRawHeaders` splits lines on any run of CR/LF and erases NUL before parsing
  (`http_util.cc:813-841`).
- HTTP/2: `HeaderCoalescer::AddHeader` refuses any control character but tab in a value (`net/spdy/header_coalescer.cc:110`).
- HTTP/3: `quic_spdy_stream.cc:1978` refuses NUL/CR/LF.

So the only way in is `state.json` itself (a damaged or edited file; the JSON escapes `\r`, `\n`, `\u0000` parse
fine). Fixed anyway, since the cost of being wrong is a crash at every start:
`ReadListStates` keeps a validator only if `SafeValidator` passes it (printable ASCII, at most 256 bytes; stricter
than the CHECK), `OnDownloaded` stores only values that pass it, and `StartRequest` checks
`net::HttpUtil::IsValidHeaderValue` once more right before `SetHeader`. A dropped validator costs one full download
instead of a 304.

The same pass made every other `state.json` field safe to use as read (`list_state.cc`): a `file` must be exactly
`CopyFileName(id, sha256)` with a 64-char lowercase hex sha256 (so never a path, `state.json`, or non-ASCII, which
`FilePath::AppendASCII` DCHECKs on), counts are clamped (`failures` 0..100, so `1 << (failures - 1)` in `Backoff`
is never a negative shift and `++failures` never overflows), unknown list ids are left out. Proven by
`//bone/adblock:bone_adblock_unittests` (`list_state_unittest.cc`).
