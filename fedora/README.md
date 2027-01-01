# (not)AI Files — Fedora 0.5.1

Native Rust/GTK4 local file explorer for Fedora x86_64 (GTK 4.24 tested).
No Python, PyGObject or Pillow runtime. Unpack the archive and run `./launch`.
Use `./launch --open /path/to/folder` to open a folder directly, or
`./install-user.sh` to explicitly register the desktop launcher (older
version directories are retained). `./notai-files` dispatches CLI commands
through the same ELF as the app.

- Overview, recents, document/image/video/music/archive/APK/artifact/code
  categories, favorites, search, freshness/name/type sorting, hidden files
  and start preference. Rust filesystem/SQLite core runs in process.
- Virtualized GTK ListView; two bounded image workers and 256-entry RAM cache.
  Local PNG/JPEG/WebP/GIF first image/BMP/TIFF previews, EXIF orientation,
  bounded regular-file reads, and icon fallback. Custom icon/preview paths
  and version badge come only from the pinned provenance ABI and are reopened
  with safe relative path traversal; no HTML execution.
- Native copy-only drag/drop up to 32 ordinary local files or folders. No replacement;
  originals retained. Explicit clipboard cut moves regular files across
  filesystems through complete verified copy and private quarantine; if
  source/destination changes or removal cannot be proven safe, retain source
  (report its preserved location if a concurrent name blocks restoration).
  Same-FS rename/move uses atomic no-replace. Recursive copy traverses
  ordinary files and folders without following symlinks, stages a private copy,
  and publishes only a complete tree with atomic no-replace. Nested mount
  points and special files are refused. Copies use private permissions; not a
  metadata-preserving archival snapshot. Cross-filesystem directory move is
  refused explicitly: copy, check the destination and manually trash source. System trash requires
  confirmation; no permanent-delete action.
- Explicit selected-file provenance verifier supports a one-time public PEM
  trust anchor picker. A valid but unanchored signature does not imply origin
  trust; the app does not change keyrings, sign, or upload files.
- Local settings/index stored privately under XDG data directory; no network.
  Metrics are on demand. Existing ABI 1 core source and hashes remain pinned.

CLI: `notai-files list PATH recent`, `index ROOT...`, `query artifacts "" type`,
`metrics`, `--version`. One native ELF serves all.

Preview: mapped native UI and typed GTK drop tested in a private Wayland
virtual display on synthetic fixtures. Physical desktop and pointer-driven
cross-app gestures remain unverified. Fedora 0.4.0 is unchanged.
