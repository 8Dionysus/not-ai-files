# (not)AI Files · Fedora native GTK4 prototype

Experimental preview, separate from the existing 0.4.0 release. Unpack
and run `./launch`. No Python interpreter, PyGObject, Pillow or subprocess
per folder listing. Native Rust UI links the installed GTK4/GIO/GdkPixbuf
libraries directly, plus SQLite. Requires compatible GTK4 runtime (tested GTK 4.24/Fedora 45),
GdkPixbuf image loaders and the standard Linux runtime. Does not install or
change the existing application.

- Direct in-process Rust file-list/index/query core retained; CLI uses the same executable; virtualized
  GtkListView with recycled rows rather than constructing every row eagerly.
- Overview, local folders, recent/index categories, favorites, path navigation,
  current-folder search, sorting, hidden files and start-screen preference.
- Two lazy preview workers, bounded 256-item memory cache, no HTML execution;
  native PNG/JPEG/WebP/BMP/TIFF image decode with bounded source/dimensions
  and generic icon fallback on invalid/unsupported input. GIF is intentionally
  not decoded yet pending a bounded first-frame path; other unsupported formats
  retain their icon.
- Explicit version badge from the original pinned Rust provenance ABI;
  generic artifact icons instead of custom icon/preview raster selection.
- Native copy-only file drag/drop to folder or current directory, at most 32
  ordinary local files; source is retained. Copy uses pinned directory,
  no-follow source and atomic no-clobber publication. Rename/move refuse
  replacement; cross-filesystem move is not implemented. System trash
  requires explicit confirmation; no permanent deletion.
- Selected-file local provenance check with existing Rust verifier. An intact
  signature with unanchored key is not proof of author identity. Explicit key
  anchor picker not yet implemented.

Mapped virtual Wayland smoke: actual 300-item synthetic folder, native PNG
decode, exact provenance version badge, typed GTK file-list drop onto folder
with original preserved. 205 GTK list rows bound for the 300 entries; no
physical desktop test, pointer-driven cross-app drag, or full UI regression.
Remaining parity: custom artifact icons, GIF, key anchor selection, cross-FS
move and richer settings/visual refinements. Not production replacement yet.

Package uses the exact provenance-core ABI and already verified binaries from
the prior published 0.4.0 archive; not rebuilt or re-versioned here.
