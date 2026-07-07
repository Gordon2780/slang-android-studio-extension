# Slang Flutter Helper for Android Studio

Slang Flutter Helper is an Android Studio plugin for Flutter projects that use
[`slang`](https://pub.dev/packages/slang). It creates a translation key from
selected text, writes the entry to the base translation JSON file, and replaces
the selection with a generated translation accessor.

## Features

- Select a Dart string and press `⌥+4` on macOS.
- Or select a string, right click, and choose `Slang > 添加多语言（⌥ + 4）`.
- Generates snake_case keys:
  - `"Hello {userName}"` -> `hello_user_name`
  - `"hello world"` -> `hello_world`
- Replaces selected text with a slang accessor:
  - `Translations.of(context).hello_world`
  - `context.t.hello_world`
- Writes the new key to the base JSON file detected from `slang.yaml`.
- Automatically imports the generated slang Dart file.
- Runs the slang generator after adding a key.

## Settings

Open Android Studio Settings and search for `Slang Flutter Helper`.

- `Call prefix`: default `Translations.of(context)`.
- `Translation file`: base translation JSON file relative to project root.
  Empty means auto-detect from `slang.yaml`, then fallback to
  `assets/translations/en.json` and `lib/i18n/strings.i18n.json`.
- `Generated file`: generated slang Dart file relative to project root.
  Empty means auto-detect from `slang.yaml`, then fallback to common generated
  file paths such as `lib/generated/slang.g.dart`.
- `Slang command`: custom command used to generate slang files. Empty means
  auto-detect between `dart run slang`, `flutter pub run slang`, and the
  project FVM Flutter SDK when available.
- `Automatically import generated slang Dart file`: enabled by default.
- `Accessor case`: `key` for snake_case accessors, `camel` for camelCase APIs.
- `Run slang generator after adding translation`: enabled by default.

Example custom slang commands:

```text
dart run slang
flutter pub run slang
fvm flutter pub run slang
melos exec -- dart run slang
```

## Build

```bash
./gradlew buildPlugin
```

The plugin ZIP is generated under `build/distributions/`.

The default build uses the local Android Studio installation at
`/Applications/Android Studio.app/Contents`. Override `localIdePath` in
`gradle.properties` or from the command line if your installation lives
elsewhere.

## Publish

Create a JetBrains Marketplace permanent token, then run:

```bash
export PUBLISH_TOKEN=...
./gradlew publishPlugin
```

For signed uploads, also provide:

```bash
export CERTIFICATE_CHAIN=...
export PRIVATE_KEY=...
export PRIVATE_KEY_PASSWORD=...
```
