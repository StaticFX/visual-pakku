<p align="center">
  <img src="docs/icon.png" width="112" alt="Visual Pakku icon">
</p>

<h1 align="center">Visual Pakku</h1>

<p align="center">
  <b>Build, manage and share Minecraft modpacks, visually.</b><br>
  A desktop app for <a href="https://github.com/juraj-hrivnak/Pakku">Pakku</a> packs, for macOS, Windows and Linux.
</p>

<p align="center">
  <a href="https://github.com/StaticFX/visual-pakku/releases/latest"><img alt="Latest release" src="https://img.shields.io/github/v/release/StaticFX/visual-pakku?label=download&color=4c9a2a"></a>
  <a href="https://github.com/StaticFX/visual-pakku/releases"><img alt="Downloads" src="https://img.shields.io/github/downloads/StaticFX/visual-pakku/total?color=4c9a2a"></a>
  <a href="LICENSE"><img alt="License" src="https://img.shields.io/badge/license-EUPL--1.2-4c9a2a"></a>
  <img alt="Platforms" src="https://img.shields.io/badge/macOS%20%C2%B7%20Windows%20%C2%B7%20Linux-1c1b1f">
</p>

<p align="center">
  <a href="#installation">Installation</a> ·
  <a href="#features">Features</a> ·
  <a href="#first-steps">First steps</a> ·
  <a href="#building-from-source">Building from source</a>
</p>

<p align="center">
  <img src="docs/screenshots/pack.png" alt="A pack with 348 mods in Visual Pakku" width="100%">
</p>

Visual Pakku is **not a launcher**. It's where you put a modpack together, from **Modrinth, CurseForge,
GitHub and your own files, all in one pack**, and it works with the launcher you
already use: Prism Launcher, the CurseForge app, the Modrinth App and GDLauncher. Packs stay plain Pakku
files (`pakku.json`, `pakku-lock.json`, configs), so they keep working with the Pakku CLI and fit nicely into git.

<sub>Screenshots show the public modpacks <a href="https://modrinth.com/modpack/better-mc-fabric-bmc2">Better MC [FABRIC]</a>,
<a href="https://modrinth.com/modpack/cobbleverse">COBBLEVERSE</a> and <a href="https://modrinth.com/modpack/vanilla-perfected">Vanilla Perfected</a>,
imported from Modrinth. They belong to their authors.</sub>

## Features

### One pack, every source

A single pack can mix all of these:

| Source | What you get |
| --- | --- |
| **Modrinth** | search and add mods, resource packs and shaders, no account needed |
| **CurseForge** | from the browser (no API key) or with your key; even mods that block third-party downloads |
| **GitHub** | mods published as GitHub releases: paste the repository's link, pick the release and the file that fits |
| **Your own files** | any `.jar`, resource pack or shader you have locally |

A mod that is on both Modrinth and CurseForge is kept as **one** entry with both links, so the pack can be
exported to either platform. Dependencies are resolved across sources: a Modrinth mod that needs a library
you have from CurseForge is satisfied. Filter the list by source to see where everything comes from.

<table>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/home.png" alt="Your modpacks">
      <h3>All your packs in one place</h3>
      Create or import a pack in one place: instances from your launchers, <code>.mrpack</code> and CurseForge
      <code>.zip</code> files, modpacks from Modrinth and CurseForge, or packs from a Git repository. Each card shows
      its launcher and loader, waiting updates and better sources, and plays the pack from here.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/configs.png" alt="The config editor">
      <h3>Configs without a text editor</h3>
      Every config file of the pack, grouped by mod and searchable down to single options. Switches, numbers with
      their range and choices, with the mod's own description, or the plain text. Comments and order stay as they were.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/graph.png" alt="The dependency graph">
      <h3>See what depends on what</h3>
      A dependency graph for every mod, the shared libraries at a glance, and missing dependencies, side conflicts
      and duplicates caught before you apply anything, usually with a one-click fix.
    </td>
    <td width="50%" valign="top">
      <img src="docs/screenshots/review.png" alt="Reviewing planned changes">
      <h3>Change, review, apply</h3>
      Add mods, change their side, update them with a check that reads what the jars require, and edit configs.
      Everything lands in a change list first: review the exact file diff, apply it, save it as a version and update
      your launcher instance, step by step.
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <img src="docs/screenshots/upload-check.png" alt="An upload stopped on mods that don't allow sharing">
      <h3>Licenses checked before you share</h3>
      Before an upload, Visual Pakku reads the license each local mod states. Mods whose own information doesn't
      allow sharing don't go to public repositories: link them to Modrinth or CurseForge, or keep them on your
      computer only. See <a href="#mod-licenses-and-sharing">Mod licenses and sharing</a>.
    </td>
    <td width="50%" valign="top">
      <h3>Better sources, found for you</h3>
      Visual Pakku reads what each local jar says about itself and looks for it on Modrinth and CurseForge, Modrinth
      first. A banner tells you what it found; review every match, from where to where, before linking. Linked
      files get updates like any other mod.
      <h3>Checked before you open it</h3>
      Right after the start, every pack in your library is checked in the background: updates, better sources,
      problems and the linked instance. A pack shows the results the moment you open it, also after a restart.
      <h3>Download by hand, made easy</h3>
      Some authors block downloads through other apps. For those, a Download button opens the file on
      curseforge.com, and Visual Pakku picks it up from your Downloads folder.
    </td>
  </tr>
</table>

- **Your launcher stays in sync**: link a launcher instance and Visual Pakku shows what it's missing and updates
  it; or export to Prism, CurseForge, Modrinth App or GDLauncher, or as `.mrpack`, CurseForge `.zip` or server pack.
- **Git built in**: every pack has a history. Save versions, upload them to GitHub (or any Git server, with
  mirrors), and share the pack with friends.
- **Modrinth first**: works fully without any account or API key. CurseForge is optional.
- **Right-click a mod** to pin its version, find it on external sources, or link it to a source by hand.

## Installation

Download the file for your system from the
**[latest release](https://github.com/StaticFX/visual-pakku/releases/latest)**. The installers bring their own
Java runtime, you don't need to install Java.

| System | File |
| --- | --- |
| macOS, Apple silicon (M1 and newer) | `Visual-Pakku-<version>-mac-arm64.dmg` |
| macOS, Intel | `Visual-Pakku-<version>-mac-x64.dmg` |
| Windows 10/11, 64-bit | `Visual-Pakku-<version>-windows-x64.exe` |
| Windows 11 on ARM | `Visual-Pakku-<version>-windows-arm64.exe` |
| Linux (Debian, Ubuntu, Mint …) | `Visual-Pakku-<version>-linux-x64.deb` (or `-arm64`) |
| Linux (Fedora, openSUSE …) | `Visual-Pakku-<version>-linux-x64.rpm` (or `-arm64`) |
| Linux, any distribution | `Visual-Pakku-<version>-linux-x64.AppImage` (or `-arm64`) |

`SHA256SUMS.txt` in the release lists the checksums if you want to verify a download.

### macOS

1. Open the `.dmg` and drag **Visual Pakku** into **Applications**.
2. Start it from Applications.

> [!IMPORTANT]
> **"Visual Pakku" can't be opened / is damaged?** Visual Pakku isn't notarized by Apple yet (that needs a paid
> Apple Developer account), so macOS blocks it on the first start. It's safe to allow, once:
>
> - **System Settings → Privacy & Security**, scroll down to the message about Visual Pakku, click
>   **Open Anyway** and confirm, **or**
> - run this in Terminal:
>   ```bash
>   xattr -dr com.apple.quarantine "/Applications/Visual Pakku.app"
>   ```
>
> After that it starts normally, and updates from inside the app don't ask again.

### Windows

1. Run the `.exe`. It installs for your user only, no administrator rights needed.
2. Start **Visual Pakku** from the Start menu.

The installer isn't code-signed yet, so Windows SmartScreen may say it "protected your PC". Click
**More info → Run anyway**.

### Linux

- **`.deb`**: `sudo apt install ./Visual-Pakku-<version>-linux-x64.deb`
- **`.rpm`**: `sudo dnf install ./Visual-Pakku-<version>-linux-x64.rpm`
- **AppImage**: `chmod +x Visual-Pakku-*.AppImage`, then start it. If it complains about FUSE, install
  `libfuse2` (Ubuntu 22.04+: `libfuse2t64`) or run it with `--appimage-extract-and-run`.

Tokens are kept in the Secret Service (GNOME Keyring, KWallet) when `secret-tool` is installed.

## Updates

Visual Pakku checks GitHub for a new release when it starts, at most about once a day, and shows it in the top bar.

- Click it for the release notes; **Skip this version** hides that release.
- **Update** downloads the right file in the background and checks its size and checksum.
- **Restart to update** closes Visual Pakku, installs the new version and starts it again. On Linux, `.deb`
  and `.rpm` packages open in your software installer instead (they need administrator rights).

Your packs, settings and tokens are never touched by an update. Turn off the automatic check or check by hand
in **Settings → General**. The check only asks the public GitHub API for the latest release; it sends no
account or personal data.

## First steps

On the first start, a short guide walks you through the app. You can open it again any time in
**Settings → Misc → Show again** (Settings is the gear at the bottom of the left rail).

1. **Bring in your instances**: Visual Pakku finds instances of Prism Launcher, the CurseForge app, the
   Modrinth App and GDLauncher and turns the ones you pick into packs.
   - Mods are matched on Modrinth (and on CurseForge where possible).
   - Anything else stays a local file, and configs come along.
   - Your launchers aren't changed.
2. **Connect accounts** (both optional):
   - **GitHub**: sign in in the browser, or Visual Pakku reuses a login from the GitHub CLI (`gh`) or your git credentials.
   - **CurseForge**: paste an API key to search CurseForge too (see below).
3. **Open a pack** (click it in the library or the left rail):
   - Add mods, change their side (client/server) or remove them. Right-click a mod for more.
   - Review the **planned changes** and apply them, then **Save version**.
   - **Link instance…** keeps the instance you play in up to date; **Install in a launcher…** makes a new one.

Packs are saved in `~/Visual Pakku` by default. You can change the folder in the guide.

## CurseForge API key (optional)

Without a key, Visual Pakku searches and adds from Modrinth. CurseForge files in imported packs still
work:

- Files that may be redistributed are downloaded from CurseForge's CDN.
- For mods whose authors block third-party downloads, Visual Pakku opens the download page in your
  browser and picks the file up from your Downloads folder (or the folder set in **Settings → Storage**).
  It works like Prism Launcher does.
- A mod can be linked to its CurseForge page, so a CurseForge export lists it instead of including the
  file. Visual Pakku checks the link through [cfwidget.com](https://www.cfwidget.com/), a free service
  that copies CurseForge's public project pages. Only the project's name is sent there; the file itself
  stays on your computer and is matched by its name and size against the files cfwidget lists. This
  check is also used when you add a CurseForge mod that the pack already has from Modrinth, even with a key.

With a key you can also search and add CurseForge mods and modpacks. Keys come from
[console.curseforge.com](https://console.curseforge.com) under **API keys**. Visual Pakku looks for a key
in this order:

1. the environment variable `CURSEFORGE_API_KEY`
2. `visualpakku.local.properties` in the working directory or the app data folder:
   ```properties
   curseforge.apiKey=...
   ```
3. **Settings → Accounts → CurseForge**, or the key from the Pakku CLI (`~/.pakku/credentials`)

The key is stored only on your computer and never committed anywhere.

## GitHub and other Git servers

Every pack can be linked to a Git repository (the **History** tab):

- create a new repository on GitHub, or link an existing one
- save versions, upload, get new versions, work on branches
- invite friends

The import wizard can also clone packs from GitHub. Public repositories need no login.

**Signing in to GitHub**: **Settings → Accounts → Sign in with GitHub** opens GitHub in the browser with a
short code. Visual Pakku also finds an existing login from the GitHub CLI (`gh auth login`) or your git
credential helper.

**Other Git servers** (Gitea, Forgejo, GitLab, your own …): in the History tab, **Use another Git server…**
takes the repository's address.

- HTTPS addresses use an access token from that server.
- SSH addresses (`git@host:owner/pack.git`) use your own SSH keys through the installed `git`.
- **Mirrors**: add more remotes, and every upload goes to all of them.

Tokens are stored in your system's password store (macOS keychain; Windows: encrypted for your user; Linux:
Secret Service), never in the settings file. Local git runs through JGit, so `git` only needs to be installed
for SSH.

## Mod licenses and sharing

Visual Pakku doesn't host or distribute mod files. When you upload a pack, it goes to your own repository,
under your own account. You are responsible for having the rights to everything you upload.

Before each upload, Visual Pakku reads the license each local jar declares (`mods.toml`,
`neoforge.mods.toml`, `fabric.mod.json`) and, where known, CurseForge's "allow distribution" setting:

- **Public repositories** (and servers where it can't tell): mods whose own information doesn't allow
  sharing aren't uploaded. You can link them to Modrinth or CurseForge instead, or keep them on your computer only.
- **Private repositories**: you confirm once per repository and set of files that you have the right to share them.

This check is a best-effort aid based on the mods' own metadata. It can be wrong, and it isn't legal advice.
Visual Pakku comes without warranty and with limited liability, see articles 7 and 8 of the [EUPL-1.2](LICENSE).

Files whose author blocks other apps on CurseForge are never downloaded by Visual Pakku: it opens the
download page in your browser.

## Troubleshooting

Visual Pakku writes a log file. Open it under **Settings → Misc → Open log**, or go to:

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
README_PACKS=<dir> ./gradlew :desktop:test --tests '*ReadmeScreenshots*'   # the README's screenshots (see the test)
./gradlew :desktop:packageDmg   # macOS installer (on macOS)
./gradlew :desktop:packageDeb   # Linux packages (on Linux; also packageRpm)
```

Installers end up in `desktop/build/compose/binaries/main/`.

### Releasing

The version lives in one place: `appVersion` in `gradle.properties`.

1. Bump `appVersion` and write the notes to `release-notes/<version>.md` (for example
   `release-notes/1.2.0.md`). Commit and push.
2. Tag and push the tag:
   ```bash
   git tag v1.2.0 && git push origin v1.2.0
   ```
3. The [release workflow](.github/workflows/release.yml) does the rest:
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
- **Language**: English first. Every text is in `core/src/main/i18n/strings.en.properties` and
  `strings.de.properties`; the build turns them into one Kotlin object, `S`, and fails when a German text
  is missing or its placeholders don't match. German can be chosen in Settings and in the first-run guide.
- **UI**: a subtle block-game theme.
  - Headings use Monocraft and body text uses Inter.
  - Icons come from Lucide (as ImageVectors in `theme/Icons.kt`).
  - The licenses are in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
- **Updates**: `core/update/Updater` reads `/releases/latest` of this repository, picks the installer by
  its name suffix (`-mac-arm64.dmg`, `-windows-x64.exe`, `-linux-x64.AppImage`, …) and verifies it against GitHub's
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
