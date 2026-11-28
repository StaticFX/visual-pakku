# Visual Pakku

A desktop app for macOS and Windows that manages Minecraft modpacks visually. It's a graphical home for
[Pakku](https://github.com/juraj-hrivnak/Pakku) packs. It is **not a launcher**: it works with Prism Launcher,
the CurseForge app, the Modrinth App and GDLauncher.

- **Import from anywhere**: instances from your launchers, `.mrpack` and CurseForge `.zip` files, modpacks
  from Modrinth and CurseForge, or packs from a GitHub repository.
- **Change manager**: collect changes first, see the exact file diff, then apply them in one go.
- **Problems caught early**: missing dependencies, client/server side conflicts and duplicates show up
  before you apply anything, usually with a one-click fix.
- **Export to your launcher**: into Prism, CurseForge, Modrinth App or GDLauncher, or as `.mrpack`,
  CurseForge `.zip` or server pack.
- **Git built in**: every pack has a history. Commit, pull, push and share packs on GitHub.
- **Modrinth first**: works fully without any account or API key. CurseForge is optional.

Packs stay plain Pakku files (`pakku.json`, `pakku-lock.json`, configs), so they keep working with the
Pakku CLI and fit nicely into git.

## Installation

Download the installer for your system from the
[latest release](https://github.com/StaticFX/visual-pakku/releases/latest):

| System | File |
| --- | --- |
| macOS, Apple silicon (M1 and newer) | `Visual-Pakku-<version>-mac-arm64.dmg` |
| macOS, Intel | `Visual-Pakku-<version>-mac-x64.dmg` |
| Windows 10/11 (64-bit) | `Visual-Pakku-<version>-windows-x64.msi` |

The installers include their own Java runtime. You don't need to install Java.

`SHA256SUMS.txt` in the release lists the checksums if you want to verify a download.

### macOS

1. Open the `.dmg` and drag **Visual Pakku** into **Applications**.
2. Start it from Applications.

The app isn't signed with an Apple Developer certificate yet, so on the first start macOS says it
"cannot be opened" or comes from an unidentified developer. To allow it once:

- open **System Settings → Privacy & Security**, scroll down to the message about Visual Pakku and click
  **Open Anyway**, then confirm, or
- run this in Terminal:
  ```bash
  xattr -dr com.apple.quarantine "/Applications/Visual Pakku.app"
  ```

After that, it starts normally.

### Windows

1. Run the `.msi` and follow the installer.
2. Start **Visual Pakku** from the Start menu.

The installer isn't code-signed yet, so Windows SmartScreen may warn about an unrecognized app.
Click **More info → Run anyway**.

### Linux

There's no Linux installer yet. Linux users can run Visual Pakku from source (see
[Building from source](#building-from-source)). Launcher detection and export work there too.

## Updates

Visual Pakku checks GitHub for a new release when it starts, at most about once a day. When there is
one, a bar at the top offers it:

- **What's new** shows the release notes.
- **Update** downloads the installer for your system and verifies its size and checksum.
- **Install & restart** (on macOS: **Quit & open installer**) closes Visual Pakku and opens the installer.
  - On Windows, the installer replaces the old version.
  - On macOS, drag Visual Pakku into Applications again and choose **Replace**.
- **Skip this version** hides that release. A newer one shows up again.

Your packs and settings are never touched by an update. You can turn off the automatic check or check
manually in **Settings → Updates**. The check only asks the public GitHub API for the latest release.
It sends no account or personal data.

## First steps

On the first start, a short guide walks you through the app. You can open it again any time in
**Settings → Show again**.

1. **Bring in your instances**: Visual Pakku finds instances of Prism Launcher, the CurseForge app, the
   Modrinth App and GDLauncher and turns the ones you pick into packs.
   - Mods are matched on Modrinth (and on CurseForge where possible).
   - Anything else stays a local file, and configs come along.
   - Your launchers aren't changed.
2. **Connect accounts** (both optional):
   - **GitHub**: Visual Pakku finds an existing login from the GitHub CLI (`gh`) or your git credentials.
   - **CurseForge**: paste an API key to search CurseForge too (see below).
3. **Open a pack**:
   - Add mods, change their side (client/server) or remove them.
   - Review the changes in **Changes** and apply them.
   - Use **Export to launcher** to play.

Packs are saved in `~/Visual Pakku` by default. You can change the folder in the guide.

## CurseForge API key (optional)

Without a key, Visual Pakku searches and adds from Modrinth. CurseForge files in imported packs still
work:

- Files that may be redistributed are downloaded from CurseForge's CDN.
- For mods whose authors block third-party downloads, Visual Pakku opens the download page in your
  browser and picks the file up from your Downloads folder. It works like Prism Launcher does.

With a key you can also search and add CurseForge mods and modpacks. Keys come from
[console.curseforge.com](https://console.curseforge.com) under **API keys**. Visual Pakku looks for a key
in this order:

1. the environment variable `CURSEFORGE_API_KEY`
2. `visualpakku.local.properties` in the working directory or the app data folder:
   ```properties
   curseforge.apiKey=...
   ```
3. **Settings → CurseForge API key**, or the key from the Pakku CLI (`~/.pakku/credentials`)

The key is stored only on your computer and never committed anywhere.

## GitHub

Every pack can be linked to a GitHub repository (the **Git** tab):

- create a new repository or link an existing empty one
- commit, pull and push
- invite friends

The import wizard can also clone packs from GitHub. Public repositories need no login.

Git runs through JGit, so no installed git is required. Commits are not signed.

To sign in, Visual Pakku reuses an existing login:

- the GitHub CLI: `gh auth login`
- your git credential helper

Alternatively, you can use the GitHub device flow with your own OAuth app. Create an OAuth app on GitHub
(**Settings → Developer settings → OAuth Apps**), enable **Device Flow**, then enter its client ID in one
of these places:

- **Settings → GitHub**
- the `VISUALPAKKU_GITHUB_CLIENT_ID` environment variable
- `github.clientId` in `visualpakku.local.properties`

The token is stored only locally.

## Troubleshooting

Visual Pakku writes a log file. Open it under **Settings → Open logs folder**, or go to:

- macOS: `~/Library/Application Support/Visual Pakku/logs/visual-pakku.log`
- Windows: `%APPDATA%\Visual Pakku\logs\visual-pakku.log` (paste this into the Explorer address bar)
- Linux: `~/.config/visual-pakku/logs/visual-pakku.log`

The logs of the three runs before are kept as `visual-pakku.1.log` to `visual-pakku.3.log`. If Visual
Pakku can't start at all, it shows an error with the log location. Please attach the log when you
[open an issue](https://github.com/StaticFX/visual-pakku/issues).

## Where things are stored

App data (settings, the list of open packs, caches) lives in:

- macOS: `~/Library/Application Support/Visual Pakku`
- Windows: `%APPDATA%\Visual Pakku`
- Linux: `~/.config/visual-pakku`

When Visual Pakku exports into a launcher instance, it remembers in `<instance>/.visualpakku/sync.json`
which files it manages. It never touches other files. Files it replaces or removes are backed up to
`<instance>/.visualpakku/backup/<time>/`.

## Building from source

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
./gradlew :desktop:packageDmg   # macOS installer (on macOS)
./gradlew :desktop:packageMsi   # Windows installer (on Windows; the Compose plugin fetches WiX itself)
```

Installers end up in `desktop/build/compose/binaries/main/`.

### Releasing

The version lives in one place: `appVersion` in `gradle.properties`.

1. Bump `appVersion` and write the notes to `release-notes/<version>.md` (for example
   `release-notes/1.1.0.md`). Commit and push.
2. Tag and push the tag:
   ```bash
   git tag v1.1.0 && git push origin v1.1.0
   ```
3. The [release workflow](.github/workflows/release.yml) does the rest:
   - it runs the tests and checks that the tag matches `appVersion`
   - it builds the macOS (Apple silicon and Intel) and Windows installers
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

### Architecture notes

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
- **Language**: English first, written as `tr("English", "Deutsch")` right in the code. German can be
  chosen in Settings and in the first-run guide.
- **UI**: a subtle block-game theme.
  - Headings use Monocraft and body text uses Inter.
  - Icons come from Lucide (as ImageVectors in `theme/Icons.kt`).
  - The licenses are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- **Updates**: `core/update/Updater` reads `/releases/latest` of this repository, picks the installer by
  its name suffix (`-mac-arm64.dmg`, `-mac-x64.dmg`, `-windows-x64.msi`) and verifies it against GitHub's
  asset digest or `SHA256SUMS.txt`.

### Updating Pakku

```bash
cd pakku && git fetch && git checkout <tag-or-commit> && cd ..
git add pakku && git commit -m "Bump Pakku"
```

The Kotlin version in `gradle/libs.versions.toml` has to match the one in
`pakku/gradle/libs.versions.toml`.

### Example pack

`samples/demo-pack` is a real Pakku pack (Fabric 1.21.1, Modrinth) with:

- client, server and both-sides mods
- dependencies
- a resource pack and a shader

Open it in the app via **Create / Import → Pakku folder**.

## License

[EUPL-1.2](LICENSE), like Pakku. Third-party licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

Visual Pakku is not affiliated with Mojang, Microsoft, Modrinth, CurseForge/Overwolf, GitHub or the
launchers it works with.
