# (not)AI Files · Проводник / Files Explorer

Autonomous Android file explorer, built on the Polka 2.3 interface. The Linux host, remote transport and QR pairing are not part of this application.

- Direct shared storage access, with no internet permission or cloud service.
- Home shortcuts, list/grid navigation, sort and hidden files, search.
- FileObserver-based updates, on-demand thumbnails, image/audio/video and text/Markdown/standalone HTML viewers.
- Multi-select, rename, create folders, copy, move, reversible trash, explicit share and import.
- No root; Android's all-files permission is requested on device. The application cannot access protected private app directories (Android/data and Android/obb).
- Trash is a separate directory in shared storage. Moving an item into trash does not permanently erase it; restore via undo or move it out manually. No automatic emptying.
- Search is deliberately bounded to 100,000 entries or 500 matches in this initial version. Search includes shared storage only.

## Build

JDK 21, Android SDK 37.2, Build Tools 37.0.0 and Gradle 9.9.4. Android 14+.

```sh
cd телефон
gradle assembleDebug
# For emulator: gradle assembleDebug -Pabi=x86_64
```

For a signed release, set `POLKA_SIGNING_PROPERTIES` to a local properties file containing the password for a sibling `polka.p12` keystore (alias `polka`). Keep that file and the keystore outside version control.

Package: `work.maister.polka.local`. (not)AI Files (formerly Polka Local) coexists with remote Polka; both have independent permissions and settings. The existing package and signing key are retained, so update-in-place preserves permissions and settings. Android label: «Проводник» in Russian, “Files Explorer” otherwise.

## Development

`LocalFiles.kt` is the local filesystem backend. `Model.kt`, `Browser.kt`, `Screen.kt`, `Viewer.kt` and `Look.kt` retain the original UI foundation. `LocalThumbnail.kt` handles bounded local preview generation. The local development branch is independent of upstream Polka.

## Verification (0.1)

- Android 35 x86-64 emulator, debug build: permission request and system settings grant; home; folder navigation; TXT reader; rename; copy with collision suffix; trash; manual restore from trash; filename search; folder creation; external file appearance via FileObserver; image viewer. Test files were synthetic. No crashes reported by the emulator crash buffer.
- ARM64 release: APK is 3,989,074 bytes, package and Android minSDK checked; signature verified; no INTERNET permission in merged manifest. SHA-256: `0f936202ec3ae076f0423dc661cfcbafb6bdb5400453d7a8cd4fa58a0d13edc5`.
- Still to verify on physical Android: large-file transfer and media playback, performance and compatibility with HyperOS, and secondary volumes. The original Polka installation is independent.

## Polka Local 0.2

- 18 configurable virtual categories: documents, images, video, music, archives, APK, downloads, favorites, screenshots/recordings, camera, recorder, Telegram, artifacts (HTML/HTM), code, books, tables, 3D models and fonts.
- The overview displays the first 12 enabled categories; expand the rest with «Ещё». Category visibility and order persist locally; reset or rearrange them in «Настроить типы».
- Recent files: up to 500 most recently modified non-hidden shared files, grouped by date with collapsible days and a four-column preview grid. Favorites are maintained locally with a star action on selected files.
- On-demand cancellable shared storage catalogue, rebuilt on refresh and after app mutations; foreground navigation reuses a fresh catalogue for 15 seconds. Scanning stops at 200,000 entries and the UI marks a partial catalogue. Android private folders and trash remain excluded.
- Separate adaptive folder/bookshelf launcher icon. Same package and release signing certificate as 0.1.
- ARM64 release: 4,021,882 bytes; SHA-256 `6f9de669894e4424b481f4d4be5d9210793c1c1e030d77a7e503966ecc7b706b`. Signature and version verified. Physical device performance has not yet been measured.
- Android 35 emulator QA: archive, APK, document, image, screenshot, camera and music categories; recent grouping today/yesterday; adding and retrieving favorites; reordering/hiding types and settings persistence after a process restart; artifact category and actual offline HTML render. No crash buffer entries. Some additional extension categories were compiled but not individually exercised in the UI.

## Polka Local 0.3

- Drag categories directly on Overview (long press) or use the immediate grip in category settings. Keyed spring placement, lifted card, haptic feedback, edge autoscroll, cancellation and persisted order. Accessibility move actions remain available in settings.
- Recents first read Android's MediaStore index; a cancellable background catalogue merges unindexed files and reconciles the final ordering. Full traversal caches the root and uses a single no-follow attribute read per entry rather than repeated canonicalization/stat calls. No file paths are logged.
- Android 35 x86-64 debug QA: actual touch drag in settings and long-press horizontal drag on overview, both persisted; recent view tested on 2,517 synthetic files. Indexed 17 rows in 104 ms; full traversal 547 ms. These are emulator backend timings, not 13T full UI timings. No crash-buffer entries.
- ARM64 signed release: 4,038,270 bytes, APK version 0.3/code 3, same signature; SHA-256 `9b6cc8d3430f2663a673a602248ee07664cc8e518f1f5064670ecc432d0aa37e`.

## Polka Local 0.4

- Performance investigation on physical Xiaomi 13T, Android 16, release 0.3: 500 indexed recent rows in 91 ms; full traversal of 16,579 files in 6.8 s. Observed frame statistics were aggregated across user navigation (p50 7 ms, p95 11 ms, p99 16 ms with rare long frames); they do not identify a particular flow.
- All collections now consume the Android index immediately, supplemented with incremental unindexed discoveries until the background traversal completes. Folder enumeration and search use one no-follow stat per entry; sorting and category filtering run off the UI thread. Image path validation is asynchronous. The thumbnail cache remembers unavailable previews and detached layouts are removed from the transition-location cache.
- Android 35 x86-64 debug QA: image preview, Recent, global name search and 2,500-file folder. Index timings in this emulator run: 500 rows 431 ms, all 2,517 rows 395 ms, full traversal 781 ms, folder list 428–467 ms. Scroll timing was noisy due to concurrent compilation/software rendering and is not a device-performance claim. Physical 0.4 follow-up needed.
- ARM64 release 4,038,270 bytes, package version 0.4/code 4, same verified signature. SHA-256 `c1c54736977aeef2952fa997639d8281567cb58311c4e7cf1636b4dcc9e5c9ad`.

## Polka Local 0.5

- Fixed compact sort selector: recent (default), type then natural alphabetical order, alphabet. Type groups have visible headers; recent retains date groups in time mode. Sorting by size remains in the folder menu. Collation keys are computed once per entry; sorting still runs off the UI thread.
- Compact centered action bar for search, refresh, list/grid and settings; search expands into editable field and collapses on close. Folder tools include import/create and hidden-file settings. Collection view mode and selectable start tab (Overview or Recent) persist.
- APK archives display their own decoded application icon and open directly in the trusted system package installer. The new REQUEST_INSTALL_PACKAGES permission is for the usual Android confirmation flow, not silent installation. APKS/XAPK require a separate split-package installer.
- Bounded sampled image / media / PDF / APK previews: 24 MiB memory LRU, private disk cache targeted at 32 MiB with periodic cleanup, async loading and per-file-version keys. Disk writes do not delay display.
- Android 35 x86-64 debug QA: date order; natural Alpha2 before Alpha10; type headers/order; actual startup after force-stop; expandable search; rendered APK icon; system PackageInstallerActivity confirmation for a synthetic signed APK (no installation performed); cache entries created. No crash-buffer entries.
- Physical 13T 0.4 follow-up: 500-row index 22–81 ms; full ~16,490 indexed rows 105–294 ms; complete 16,581–16,582-file scan 2.961–3.147 s (0.3 baseline 6.8 s). 0.5 cache timings on device not yet measured.
- ARM64 release version 0.5/code 5, 4,054,826 bytes; same signing certificate. SHA-256 `e498ec7fc653346ec50df7e0fc5327286fb6108bb11ac3fd81d2b91c4ad2fbff`.

## (not)AI Files 0.6

- Storefront brand: (not)AI Files.
- Localized launcher and share-target names.
- Update-compatible package and signing key retained.

### Значки артефактов

В списке и плитках HTML, 3D-моделей и блокнотов автоматически выбирается нативный значок. При наличии локального паспорта используется его тип и статическое растровое превью/значок. Если паспорта нет, используется расширение и ограниченное статическое чтение HTML: код HTML не выполняется, WebView не запускается, сетевые ресурсы не загружаются. Версия появляется только из явного поля, а не из имени файла.

Пример `report.html.artifact.json` рядом с `report.html`:

```json
{
  "artifact_id": "report-2026",
  "version": "1.2.3",
  "kind": "report",
  "icon": "assets/report.png",
  "preview": "assets/report-preview.webp"
}
```

Совместимый контракт: `kind` — `web|report|dashboard|slides|interactive|model|code`.
Для `abyss.provenance/1.0` поля отображения помещаются в необязательный объект `presentation`; исходный хеш `artifact_id` паспорта сохраняет свой смысл. Подписанный конверт `abyss.signed-passport/1` читается через `observation.presentation` только как заявленная информация, без отметки подтверждённой подписи. Версия — строка до 32 букв/цифр или знаков `._+-`, начало с буквы либо цифры.
Точные sidecar: `<имя целиком>.artifact.json`, `<имя целиком>.provenance.json`, `<имя целиком>.passport.json`. Файлы `<основа>.artifact.json`, `artifact.json`, `manifest.json` принимаются только с полем `entry`, точно равным имени артефакта.
HTML может объявить `<meta name="abyss:version" content="1.2.3">` и аналогичные `abyss:artifact_id`, `abyss:kind`, `abyss:icon`, `abyss:preview` внутри head; комментарии и script/style игнорируются. Встроенный конверт AbyssProvenance v1 распознаётся в конце HTML в пределах лимита чтения 64 КиБ. Более крупный паспорт лучше передать sidecar в поддерживаемом размере.

Иконка/превью: относительный локальный путь PNG/JPEG/WebP, не более 8 МиБ, без символических ссылок и выхода за каталог артефакта. Метаданные до 64 КиБ, декодирование только при отображении, ограниченные размеры и параллелизм, собственный ограниченный кэш. Изменение sidecar или изображения автоматически подхватывается при следующем создании элемента экрана/повторном открытии списка. Никаких изменений исходных файлов.

## 0.8.1 preview — refresh and private vault

- Pull from the top of a list, grid, overview or recents: release at the short threshold to refresh; at the separately armed long threshold to open the vault. Back returns to the selected folder and saved layout.
- App-private encrypted vault, auth-per-use Android Keystore wrapping, AES-256-GCM authenticated chunks and encrypted names; no plaintext staging or thumbnails. Originals are copied, never moved on import.
- Lock on background, screen-off, close and idle; secure window; explicit encrypted backup/recovery, with cloud and device-transfer exclusions (subject to Android/OEM behavior). See [VAULT.md](VAULT.md) for the format, recovery and limitations.
- Android 35 emulator: real PIN, SAF import, ciphertext and unique-marker leak checks, integrity check, relock after Home/process stop, portable encrypted restore after clearing test app data/keys; corrupt/truncated/reordered/cross-object ciphertext, wrong key/passphrase, incomplete/staged imports rejected. Real combined grid and Overview short/deep/back verified; folded Recents individually unverified. Physical-phone hardware backing and performance not yet measured on this version.
- Signed ARM64 APK: 4,171,262 bytes; SHA-256 `52501a50d250dce2ad5432ab17832011688890755ff625ccac12f94cb1996017`; same previous app signing identity. Preview, retain original files and a verified independent encrypted backup.

## 0.8.2 preview — list preparation and thumbnail pressure

- Collection filtering, row construction, groups and counts are all prepared off the UI thread as one immutable snapshot. Rapid filter/folder changes cancel obsolete projection work; the visible list no longer rebuilds all row objects or counts on Main. Row-address strings are materialised and cached only when a visible row key or action needs them. Folder automatic grid heuristics are calculated when the listing is prepared, not on every recomposition.
- Extension-category lookup tables are reused, rather than allocating sets for each individual candidate. Large catalogue/effect keys use immutable snapshot identity.
- Disk thumbnail compression is serialised separately from the bounded decoder pool, with no write wait on the display path.
- On a synthetic 200,000-entry JVM fixture, using the same production category logic and equal category counts: Code allocated 392,000,056 → 9,600,056 bytes per median pass; Models 198,400,024 → 9,600,056. In one before/after run p50 CPU/wall operation times were 72.48 → 10.56 ms and 29.63 → 9.85 ms; these are host JVM operation timings under shared load, **not phone startup or UI frame timings**. Downloads allocation unchanged. The exact membership rules and order/group/count behavior are tested with `qa/catalog-performance/run.sh` (optionally `--bench`) using cached Kotlin 2.5 compiler dependencies.
- No change to package identity, storage permissions, local-only operation or vault format. Physical Android startup, scroll and thumbnail latency require on-device QA.

## 0.8.3 preview — quick refresh, real reconciliation

One MediaStore catalogue query supplies all collections and the recent subset.
On successful query, the provisional snapshot is immediately published and
pull-refresh releases; the list keeps an explicit “уточняю” indicator until
the bounded physical walk completes. Previously observed files absent from
the index remain in the provisional snapshot, then the actual walk replaces
it. A null/failed index waits for physical reconciliation. Repeated refresh
requests join the in-flight job; only actual app file operations during a walk
queue a follow-up. Refreshing an ordinary folder does not rebuild the global
catalogue. Error/limited scans are not represented as complete inventories.
