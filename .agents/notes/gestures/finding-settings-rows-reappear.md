---
name: Hidden settings rows come back when a page rebuilds; Bone re-prunes on attach
description: Second review T5 — upstream rebuilds some preference screens on resume/after sub-pages, re-adding rows Bone hid; BoneSettings now prunes whenever a row view attaches
---

`BoneSettings` removed rows once in `onFragmentViewCreated`. Pages that rebuild their preference list (resume, return
from a sub-page) brought them back. It now also adds a `RecyclerView.OnChildAttachStateChangeListener` to each hidden
page's list and prunes on attach, which covers every rebuild without hooking upstream fragments.
