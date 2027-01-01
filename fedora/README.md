# (not)AI Files — Fedora 0.4.0

Local explorer, independent of network Polka. Rust filesystem core, GTK4/PyGObject native desktop shell, SQLite metadata index and common abyss-metrics. Design follows Polka Local 0.5 (compact navigation, recents, artifact category, indexed search). Local-first application.

Run from the source directory after cargo build --release --offline:
./notai-files-gtk. Portable archive: unpack and run ./launch.
Explicit optional ./install-user.sh in the archive registers a per-user desktop shortcut: English **Files Explorer**, Russian **Проводник**, brand **(not)AI Files**. Not installed automatically. Fedora x86_64 with GTK4, system SQLite, Python3/PyGObject.

- Local folder browsing, parent/home/path navigation; file names (including non-UTF8 Unix filenames via encoded path) opened with OS viewers.
- Search in current folder; freshness, name, type+name sorting; folders first. Hidden files option.
- Recents and type categories (documents, pictures, video, music, archives, APK, artifacts incl. HTML and 3D, code, other). SQLite index of standard XDG folders, built asynchronously on first category use and refreshed on demand. Limits: depth 8, 50k files, 1000 newest query matches. No access to external network.
- Favorites, start-screen selection, system memory/disk panel.
- File copy/move through GIO without overwriting, rename, new folder and confirmed OS trash; no permanent deletion. Recursive directory copy not implemented. No user files altered in test.
- UI is first functional list-view build: thumbnails, configurable/reorderable types, background incremental indexing and richer preview still to do. Index contains local metadata, stored under ~/.local/share/notai-files (or NOTAI_FILES_STATE) in a private SQLite file. Cache does not ingest file contents.

CLI: notai-files list PATH recent; notai-files index ROOT...; notai-files query artifacts "" type; notai-files metrics.

Verification Fedora: 1 Rust unit test passed; CLI synthetic folder listing, symlinks, hidden exclusion, artifact category, case-insensitive Cyrillic search; GIO copy and move / conflict refusal in test fixture. GTK window construction passed without presenting it; full user-driven UI regression remains. 1002 files, 30 warmed listing runs incl process startup: p50 16.84 ms, p95 20.96 ms. Core 905336 bytes. No private data or user files packaged.

## 0.2.0 — artifact presentation

Artifact rows use a compact native image and an explicit version badge (absent
when no valid declared version). Reads local exact-name sidecars, matching
entry stem manifests, canonical content-bound provenance presentation, and
static abyss:* HTML meta tags. No HTML execution. PNG/JPEG/WebP assets are
bounded to 8 MiB, 4096px and 16M pixels; unsafe paths/symlinks are rejected.
Fallback is identity-derived colored glyph by kind, not a version inferred
from filenames. Conflicting/invalid metadata fields are omitted. Canonical
hash verification is bounded to files <=256 MiB and is not signature/trust
verification. No trust seal is shown. Metadata/48-pixel icons cached in a
bounded 256-entry LRU with sidecar and asset stat invalidation; two worker
threads avoid media/file I/O in GTK event loop. Requires system Pillow in
addition to GTK4/PyGObject. This is the first list-view presentation update,
not a full thumbnail gallery.

## 0.3.0 — unified native metadata and local provenance

The GTK list now obtains declared presentation fields through **abyss-provenance-core
0.2.0 ABI 1**, loaded once in-process through `ctypes`. No duplicate Python
HTML/JSON metadata parser or subprocess per row. The existing native raster
glyphs, explicit version badge, safe image decode and bounded worker cache
are retained. Core metadata rules (conflicts, canonical subject-hash binding,
path validation and raster signature checks) own the decision; Python only
renders and caches. Core 0.2 permits metadata up to 256 KiB and hashes
canonical sidecars only for subjects ≤350 MiB. If the engine is unavailable,
the normal file browser and generic icons still work, without fabricated
metadata. Non-UTF8 file names remain browseable and simply have no metadata.
Unschematized legacy observation wrappers are not accepted as canonical
provenance and are not used to infer versions.

Use **Происхождение выбранного файла** in the top bar: the explicitly selected
file is inspected read-only. A declared version is not a validated signature.
The action checks exact-name signed sidecars and supported HTML/PNG carriers.
An intact signature + subject hash with an unanchored key is labelled as such,
never trusted automatically. The optional PEM picker anchors the public key
for that one verification; no changes to keyrings, settings, source files,
registry or access. Key-and-source verification is local, not provider
attestation or authorship. Stale/tampered subjects, bad signatures and unsafe
sidecars are reported independently, not combined into a misleading verdict.
The bounded check is background-only, maximum 350 MiB for source and 4 MiB
for each portable sidecar; embedded verifier's narrower bound applies.

Package rebuilds the pinned core 0.2.0 source with private-path remapping and exact output hashes, with
their SHA-256 recorded in `PROVENANCE-CORE-RECEIPT.json`. Local package build:

```sh
./package.sh /path/to/abyss-provenance-core-0.2.0-fedora-x86_64.tar.gz
```

To run from a dev checkout instead, set `NOTAI_FILES_PROVENANCE_LIB` and
`NOTAI_FILES_PROVENANCE_CLI` to the built 0.2 release artifacts, then run
`./notai-files-gtk`. The portable archive has these adjacent automatically;
`./launch` works without setting environment variables. No cloud/network.

## 0.4.0 — preview thumbnails and copy drag-and-drop

The list displays local PNG, JPEG, WebP, GIF (first frame), BMP and TIFF
(first page) thumbnails along with existing artifact previews. Two workers
decode only the visible range plus a small look-ahead, with a bounded
256-entry in-memory photo cache keyed by file stats. JPEG orientation is
respected. Files over 16 MiB, over 24M decoded pixels, beyond 8192px,
corrupt, unsupported or unsafe files show the normal generic icon. No
video/executable/HTML rendering in the image preview path, no disk cache
or external requests. Search text survives sorting.

Drag ordinary local files onto a folder row or into the open directory.
Supports the native GTK FileList type, up to 32 files per drop, **copy
only**: symlinks, directories, remote files and existing names are rejected.
The source is not deleted. Each destination is a new private-mode file,
published atomically by no-overwrite hard-link; a failed or interrupted
source copy cannot replace an existing name. On filesystems without
hard-link support, the operation fails safely; use the existing explicit
copy/paste instead. Partial batch success is reported by copied count.
The original clipboard move action remains independent.

QA: Python photo-cache fixtures, existing provenance tests and the mapped
GTK Wayland workflow (isolated virtual monitor, real widget/controller
signals). Pointer-driven cross-application drag and physical desktop QA
remain separate; category reorder, videos/PDF thumbnails and full gallery
view are not implemented.

Reproduce local archive QA (requires Mutter, D-Bus, system GTK/PyGObject
and Pillow): `./run-ui-qa.sh /path/to/notAI-Files-Fedora-0.4.0-x86_64.tar.gz`.
It creates a separate headless Wayland monitor and temporary HOME/state,
checks the exact payload, exercises fixtures, and does not install the app.
