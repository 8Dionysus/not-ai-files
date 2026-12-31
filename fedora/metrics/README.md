# abyss-metrics 0.1

A small embeddable Rust library; no daemon, external exporter, or log payload. Can be used by Polka, Git Studio, or another native application.

```rust
let metrics = abyss_metrics::Metrics::default();
let started = std::time::Instant::now();
// successful operation
metrics.observe("list", started.elapsed());
metrics.cache(true);
let snapshot = metrics.snapshot(std::path::Path::new("/"));
```

- Fixed operation names (max 32), latest 256 durations each, total lifetime sample count.
- Nearest-rank percentiles in microseconds, `n` is reported. Don't combine distinct operations or client/server scopes.
- Linux system CPU: busy ticks / total ticks, first observation and intervals >15s have no rate. RAM: MemAvailable; process: RSS; disk: filesystem containing specified path. Network: sum of non-loopback interface byte rates, may double-count virtual interfaces.
- Android adapter uses native OS APIs, same schema and quantile semantics: app CPU per core, app PSS, system available RAM, app UID network. No root needed; no claim about whole-phone CPU. Preview-cache probes cover explicit prefetch only, not all Coil requests.
- Optional hardware fields in schema 1: average/max temperature (valid hwmon readings, not specifically CPU), max current cpufreq policy frequency in MHz (not advertised boost), and used swap in bytes. Older clients ignore additional fields; missing readings are null.
- JSON schema version 1. Null means unavailable; first sample CPU/network intentionally null. No filenames, IDs, prompts, or secrets. Counts are current-process only, no persisted history.
- Polka desktop requests snapshots on demand over its private Unix socket; paired Android uses existing pinned mutual TLS. Android shows live hardware metrics in its header and toolbar, opt-out persisted; samples only while the browser is visible (3-second interval, 8-second backoff if unavailable). Expanded phone PSS sampling runs only while the details are visible. Fedora samples while its panel is open.

Git Studio can depend on this crate with its own fixed operation labels, such as `repo_index`, `fetch_metadata`, `snapshot_write`. A local JSON response is a portable integration boundary for native consumers.
