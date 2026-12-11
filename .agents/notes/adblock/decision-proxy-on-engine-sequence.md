---
name: Ad block proxy bound on the engine sequence
description: Why Bone binds its URLLoaderFactory proxy on the adblock engine's own sequence instead of Brave's per-request UI→engine→UI hop, and the cost (decided 2026-12-09)
---

`MaybeProxyURLLoaderFactory` (UI thread) only snapshots origins and the settings map, appends a proxy pipe to the
`URLLoaderFactoryBuilder`, and posts `AdblockURLLoaderFactory::Create` to `AdblockService`'s
`SequencedTaskRunner` (ThreadPool, MayBlock, USER_BLOCKING, SKIP_ON_SHUTDOWN). The proxy's receivers live there,
so each `CreateLoaderAndStart` runs the `ADS` lookup and `Engine::matches` on that sequence and then forwards the
loader or fails it. Neither the UI nor the IO thread ever runs engine code.

Brave binds its proxy on the UI thread and hops to the engine sequence and back for every request
(`AsyncCallAndReplyWithResult`) [read]; it needs the UI thread for its header/redirect machinery and settings.
Stage 1 needs neither, and skipping two hops per request is simpler and faster.

Cost: all proxied requests, main-frame navigations included (navigation factories only check sub-frames, but they
still pass through), are serialized through one sequence; matching is microseconds, so the only visible wait is
the engine load on a cold first launch, which is the first task on the sequence (≤0.25 s on the emulator).
Stage 3 (per-loader proxies for redirects/stub responses) may need loaders on this same sequence; that is fine as
long as nothing blocks on the UI thread there.
