---
name: Parallel emulators share one netsimd; give each its own instance
description: Why an agent's emulator dies when another agent's session ends, and the launch flag that stops it
---

Seen 2026-12-10: emulators started on this machine attach to whichever `netsimd` (the emulator's Wi-Fi/BT
simulator) is already running. When the session that started it ended, systemd killed that `netsimd` with its scope
and every emulator attached to it aborted (qemu SIGABRT at the same second; journal shows the scope killing
`netsimd`, then `systemd-coredump` for the other session's qemu).

Fix: start each emulator with its own instance, e.g. `emulator -avd bone_arc -port 5554 … -netsim-args
"--instance=7"` (note the `=`; a separate `7` is rejected). Its `netsimd` then lives in the same session as the qemu
that uses it. Also always pass `-s <serial>` to adb, and keep `-memory` small (2560) when builds run alongside: an
emulator has the highest `oom_score_adj` and is killed first.
