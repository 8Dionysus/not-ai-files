# 0.8 pull gesture QA

31.12.2026 · independent Android 35 x86_64 emulator 5578; debug build success in 32 s. Temporary harness used the actual production PullRefreshPane with a 100-row LazyVerticalGrid (one or three columns) and two test counters; vault callback was an isolated counter, not a simulated secure folder or any production behavior.

| Gesture | refresh count | deep callback count | Result |
|---|---:|---:|---|
| Initial | 0 | 0 | Pass |
| Below short threshold | 0 | 0 | Pass |
| Short, then release | 1 | 0 | Pass |
| Deep, then release | 1 | 1 | Pass; does not refresh |
| Start away from top, cross top | 1 | 1 | Pass; neither action fires |
| Grid short | 2 | 1 | Pass |
| Grid deep distance with callback absent | 3 | 1 | Pass; only refresh, no lock/long label |

Screenshots captured during drag: evidence/short-pull.png, deep-pull.png, no-vault-pull.png. Verified both exact Russian release labels and distinct lock/refresh icons; short-only mode does not advertise a private folder. Harness process exit 0, crash log empty. Actual vault integration and category reordering are separate checks; reorder suppression in production is guarded by the active drag state, selection/transfer/search state, and non-user nested scroll source. The updated harness includes an additional disabled-state test for later reruns; it was not in the already-compiled first APK.

Production commit 2496c64. No real phone or main checkout changes; debug harness removed automatically after QA and never part of deliverable release.
