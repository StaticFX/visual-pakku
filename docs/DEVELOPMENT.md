# Developing Visual Pakku

How to build, test and release the app, and how it is put together. For using it, see the [README](../README.md).

## Building

Requirements:

- a JDK 17 or newer (a non-Homebrew JDK such as Temurin or Corretto is needed to build installers)
- git

```bash
git clone --recurse-submodules https://github.com/StaticFX/visual-pakku.git
cd visual-pakku
# if you cloned without --recurse-submodules:
git submodule update --init
```

```bash
./gradlew :desktop:run          # start the app
./gradlew :core:test            # core tests
./gradlew :desktop:test         # renders the UI offscreen into desktop/build/screenshots/
NETWORK_TESTS=1 ./gradlew :core:test    # also tests against the real APIs (sync, export, import)
README_PACKS=<dir> ./gradlew :desktop:test --tests '*ReadmeScreenshots*'   # the README's screenshots (see the test)
./gradlew :desktop:packageDmg   # macOS installer (on macOS)
./gradlew :desktop:packageDeb   # Linux packages (on Linux; also packageRpm)
```

Installers end up in `desktop/build/compose/binaries/main/`.

## Releasing

The version lives in one place: `appVersion` in `gradle.properties`.

1. Bump `appVersion` and write the notes to `release-notes/<version>.md` (for example
   `release-notes/1.2.0.md`). Commit and push.
2. Tag and push the tag:
   ```bash
   git tag v1.2.0 && git push origin v1.2.0
   ```
3. The [release workflow](../.github/workflows/release.yml) does the rest:
   - it runs the tests and checks that the tag matches `appVersion`
   - it builds the installers for macOS (Apple silicon and Intel), Windows (x64, ARM64) and Linux
     (x64, ARM64: deb, rpm, AppImage)
   - it installs each one on its own OS and starts it with `--smoke-test`; a failure stops the release
   - it writes `SHA256SUMS.txt` and **publishes** the release with your notes file (or GitHub's
     generated notes if there is none)

Users get the new version through the in-app updater right away. Don't create the release on GitHub
by hand; the workflow does that.

## Project structure

```
pakku/     Git submodule, included as a Gradle composite build
core/      Wraps Pakku completely (the UI never sees Pakku types): packs, import, export, sync, git, updates
desktop/   Compose Multiplatform desktop app
samples/   An example pack (made with the Pakku CLI) to try things out
tools/     Icon generator (tools/icons/make_icons.py builds the app icons from the logo grid)
```

## Architecture notes

- **Pakku has a global working directory** (`workingPath`). All Pakku operations that write go through
  `PakkuSession.withPack(dir) { … }`, which runs them one after another. Reading uses Pakku's path-explicit
  readers and needs no lock.
- **Pakku runs on its own thread** (`PakkuSession`). Pakku is built for `runBlocking` in the CLI, and its
  export rules aren't thread-safe: on a multi-threaded dispatcher, `.mrpack` exports lost entries
  (regression test: `SyncExportIntegrationTest`).
- **Search**: Pakku has none. `PlatformSearch` queries Modrinth (public) and CurseForge (with a key)
  directly. Adding then goes through Pakku with a preview including dependencies: `PakkuProjectInstaller`
  plans first, then writes exactly that plan.
- **Import**:
  - From a launcher instance, mods are recognized by hash through Pakku's `detectProjects`. Unknown jars
    become local files. For CurseForge app instances, its own metadata links files to CurseForge projects.
  - `.mrpack` and CurseForge `.zip` files go through Pakku's import, and overrides are unpacked.
- **Changes go through a cart**:
  1. pick changes
  2. review: a dry run on a copy of the pack, with the exact file diff
  3. apply, with live progress
  4. commit and push

  Exactly the reviewed files are written.
- **Export** uses Pakku's profiles (`.mrpack`, CurseForge `.zip`, server pack).
  - Each `.mrpack` file entry carries `env.client` / `env.server`.
  - Server packs leave out client-only mods, resource packs and shaders.
  - CurseForge files that may not be redistributed stay local files, so server packs still contain them.
- **Language**: English first. Every text is in `core/src/main/i18n/strings.en.properties` and
  `strings.de.properties`; the build turns them into one Kotlin object, `S`, and fails when a German text
  is missing or its placeholders don't match. German can be chosen in Settings and in the first-run guide.
- **UI**: a block-game theme.
  - Headings use Monocraft and body text uses Inter.
  - Icons come from Lucide (as ImageVectors in `theme/Icons.kt`).
  - The licenses are in [THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md).
- **Updates**: `core/update/Updater` reads `/releases/latest` of this repository, picks the installer by
  its name suffix (`-mac-arm64.dmg`, `-windows-x64.exe`, `-linux-x64.AppImage`, …) and verifies it against GitHub's
  asset digest or `SHA256SUMS.txt`.

## Updating Pakku

```bash
cd pakku && git fetch && git checkout <tag-or-commit> && cd ..
git add pakku && git commit -m "Bump Pakku"
```

The Kotlin version in `gradle/libs.versions.toml` has to match the one in
`pakku/gradle/libs.versions.toml`.

## Example pack

`samples/demo-pack` is a real Pakku pack (Fabric 1.21.1, Modrinth) with:

- client, server and both-sides mods
- dependencies
- a resource pack and a shader

Open it in the app via **Create / Import → Pakku folder**.
