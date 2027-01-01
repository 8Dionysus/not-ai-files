# (not)AI Files

Локальный проводник без обязательного облака и ИИ. Две независимые сборки в одном репозитории.

| Платформа | Preview | Возможности |
|---|---|---|
| Android 14+ / ARM64 | 0.8.2 | Категории, недавние, файловые операции, просмотрщики, иконки артефактов, локальный зашифрованный сейф |
| Fedora x86_64 / GTK4 | 0.5.1 | Локальная навигация и индекс, файловые операции, метаданные и проверка происхождения |

[Android](android/README.md) · [Fedora](fedora/README.md) · [Патчноуты и выпуск](RELEASES.md)

## Сборка

Android: JDK 21, Gradle 9.9.4, Android SDK platform 37.2 и build-tools 37.0.0.
Запустить `gradle -p android/телефон assembleRelease` для unsigned-сборки.
Подпись для обновления существующего приложения хранится **вне репозитория**.

Fedora: Rust (edition 2024), Cargo, system SQLite, GTK4/GIO/GdkPixbuf. Python/PyGObject/Pillow не нужны для запуска.
`cargo test --manifest-path fedora/Cargo.toml --locked`.

Для подписанных сборок и проверяемого пакета:

```sh
# Значения задаются локально. Никогда не добавляйте ключи/пароли в Git.
export ANDROID_HOME=/path/to/sdk
export GRADLE=/path/to/gradle/bin/gradle
export POLKA_SIGNING_PROPERTIES=/private/path/key.properties
export PROVENANCE_CORE_ARCHIVE=/path/to/abyss-provenance-core-0.2.0-fedora-x86_64.tar.gz
./scripts/build-release.sh android dist
./scripts/build-release.sh fedora dist
(cd dist && sha256sum -c SHA256SUMS)
```

Проверка уже существующего артефакта без подписи/сборки:

```sh
./scripts/verify-release.sh android dist/notAI-Files-0.8.2-arm64.apk
./scripts/verify-release.sh fedora dist/notAI-Files-Fedora-0.5.1-x86_64.tar.gz
```

Fedora использует точный ABI1 из provenance-core 0.2.0; SHA-256 входного архива
`18d1c069784deac49107bbe5f0f2c9687b00bcf7f77240f73cba5d72422fd0a8`.
Исходная ревизия `c6d4df5071b1fce8d946e894e26c16bb3c1906d0`, Cargo.lock входит в тот архив.
Сборка ядра возможна из этого исходного среза (`cargo build --release --locked`);
пакет извлекает только известные и хеш-проверенные исходные входы из archive и пересобирает ядро с remap исходных путей. Старые binary payloads не публикуются.
Любое повышение версии ядра должно проходить явную проверку ABI, тестов и изменение pin.
Локальный кэш зависимости можно хранить вне checkout.

Поддерживаемые версии Android и Fedora независимы. Версия читается из
`android/телефон/build.gradle.kts` или `fedora/Cargo.toml`.
Для Android увеличить и versionCode. После изменения кода выполнить сборку, проверку
хешей, добавить короткий патчноут, зафиксировать Git commit и создать соответствующий preview-релиз.
Не заменять существующий тег/asset молча; исправление требует новой версии.

Переход на сборку из исходников native core: задайте `PROVENANCE_CORE_SOURCE=/path/to/pinned/source` вместо архива. Скрипт сверит все входы, пересоберёт Rust в одноразовом каталоге, примет только побайтное совпадение обеих сборок с проверенной remapped сборкой ядра. Проверено Rust 1.100.1 Fedora x86_64.
