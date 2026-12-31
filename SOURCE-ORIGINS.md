# Source snapshot

Release source baselines (production source files copied from exact checked-in commits, no worktree or parent Git history):

- Android 0.8.1: `775c428c030eb769eba945eb940610579233f15b`.
- Fedora 0.3.0: `f557ec157e24adb540fc495a3bbda9ce04e7611c`.

Release-infrastructure edits in this snapshot: project-root README and release notes,
portable QA setup, safer isolated QA harness, package/version and verification scripts. Production
Android Kotlin/manifest/resources and Fedora application code are unchanged.
The pre-existing preview artifacts were verified separately; a later rebuild can differ in bytes
(e.g. signing/toolchain timestamps) and must use its own checksum.
No private history, credentials, signing files, QA records, actual vault data or user documents included.
