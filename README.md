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
  <img src="docs/screenshots/pack.png" alt="A pack with 348 mods in Visual Pakku" width="100%">
</p>

Visual Pakku is **not a launcher**. It's where you put a modpack together, from Modrinth, CurseForge,
GitHub and your own files, and it works with the launcher you already use: Prism Launcher, the CurseForge
app, the Modrinth App or GDLauncher. Packs stay plain Pakku files, so they keep working with the Pakku CLI.

## Features

- **Every source in one pack**: Modrinth, CurseForge, GitHub releases and your own jars. A mod on both
  Modrinth and CurseForge is one entry, so the pack exports to either.
- **Problems before you play**: missing dependencies, mods that don't work together, wrong sides and
  duplicates, usually with a one-click fix.
- **Debug**: when the game crashes, Visual Pakku names the mod that most likely caused it. If it can't
  tell, it finds the broken mod by turning half of them off at a time.
- **Your launcher stays up to date**: link an instance and Visual Pakku updates it, or export to Prism,
  CurseForge, the Modrinth App, GDLauncher, `.mrpack`, CurseForge `.zip` or a server pack.
- **Review before anything changes**: every change goes into a list first, with the exact file diff.
- **Configs and keybinds** without a text editor.
- **Share with friends** through GitHub or any Git server. Every pack has a history of saved versions.
- **Works without accounts.** Modrinth needs none; a CurseForge key is optional.

<table>
  <tr>
    <td width="50%" valign="top"><img src="docs/screenshots/home.png" alt="The pack library"><br>Your packs, with what each one needs.</td>
    <td width="50%" valign="top"><img src="docs/screenshots/debug.png" alt="Debug naming the mod that crashed the game"><br>Debug: the likely cause of a crash.</td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="docs/screenshots/review.png" alt="Reviewing planned changes"><br>Planned changes, reviewed before they're applied.</td>
    <td width="50%" valign="top"><img src="docs/screenshots/configs.png" alt="The config editor"><br>Config files as switches, numbers and choices.</td>
  </tr>
</table>

<sub>Screenshots show the public modpacks <a href="https://modrinth.com/modpack/better-mc-fabric-bmc2">Better MC [FABRIC]</a>,
<a href="https://modrinth.com/modpack/cobbleverse">COBBLEVERSE</a> and <a href="https://modrinth.com/modpack/vanilla-perfected">Vanilla Perfected</a>,
imported from Modrinth. They belong to their authors.</sub>

## Installation

Download the file for your system from the **[latest release](https://github.com/StaticFX/visual-pakku/releases/latest)**.
Java is included. Later updates show up in the app itself.

- **macOS**: open the `.dmg` and drag Visual Pakku into Applications.
- **Windows**: run the `.exe`. It installs for your user only.
- **Linux**: `.deb`, `.rpm` or AppImage. The AppImage needs `libfuse2` (Ubuntu 22.04+: `libfuse2t64`).

<a id="macos"></a>

> [!IMPORTANT]
> The app isn't signed yet, so the first start is blocked once.
> **macOS**: System Settings → Privacy & Security → **Open Anyway**, or run
> `xattr -dr com.apple.quarantine "/Applications/Visual Pakku.app"`.
> **Windows**: SmartScreen → **More info → Run anyway**.

On the first start, a short guide finds your launcher instances and turns the ones you pick into packs.

## CurseForge

Without a key, Visual Pakku searches Modrinth, and CurseForge mods in your packs still work:

- Mods whose authors block other apps are downloaded in your browser; Visual Pakku picks them up from
  your downloads folder (set in **Settings → Storage**).
- Mods can be linked to their CurseForge page, so CurseForge exports list them instead of including the
  file. The link is checked through [cfwidget.com](https://www.cfwidget.com/), a free service that copies
  CurseForge's public pages. Only the project's name is sent there.

With an API key from [console.curseforge.com](https://console.curseforge.com) you can also search and add
CurseForge mods and modpacks. Add it in **Settings → Accounts**. It stays on your computer.

<a id="mod-licenses-and-sharing"></a>

## Sharing and mod licenses

Visual Pakku doesn't host mod files. A pack you upload goes to your own repository. Before each upload,
Visual Pakku reads the license each local mod states: mods whose license doesn't allow sharing aren't
uploaded to public repositories. The check can be wrong and isn't legal advice; you're responsible for what
you upload. Visual Pakku comes without warranty, see articles 7 and 8 of the [EUPL-1.2](LICENSE).

## Troubleshooting

Open the log under **Settings → Misc → Open log** and attach it when you
[open an issue](https://github.com/StaticFX/visual-pakku/issues). Settings, logs and caches live in:

- macOS: `~/Library/Application Support/Visual Pakku`
- Windows: `%APPDATA%\Visual Pakku`
- Linux: `~/.config/visual-pakku`

Visual Pakku only changes the files it manages in a launcher instance, and backs up what it replaces.

## Building from source

```bash
git clone --recurse-submodules https://github.com/StaticFX/visual-pakku.git
cd visual-pakku
./gradlew :desktop:run
```

Needs JDK 17 or newer. Tests, releases and how the app is built: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## License

[EUPL-1.2](LICENSE), like Pakku. Third-party licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
Visual Pakku is not affiliated with Mojang, Microsoft, Modrinth, CurseForge/Overwolf, GitHub or the
launchers it works with.
