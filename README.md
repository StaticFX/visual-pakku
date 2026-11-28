# ModManager

Desktop-App (macOS/Windows) zum Verwalten von Minecraft-Mods und -Modpacks – **kein Launcher**.
GUI auf Basis von [Pakku](https://github.com/juraj-hrivnak/Pakku), unterstützt Modrinth und CurseForge.

## Struktur

```
pakku/    Git-Submodule, per Gradle Composite Build eingebunden (includeBuild)
core/     Kapselt Pakku vollständig (die UI sieht keine Pakku-Typen)
desktop/  Compose-Multiplatform-Desktop-App
```

## Voraussetzungen

- JDK 17 oder neuer (zum Bauen; Endnutzer brauchen kein Java, die Installer bündeln eine JRE)
- Git

## Klonen

```bash
git clone --recurse-submodules <repo-url>
# oder nachträglich:
git submodule update --init
```

## Bauen & Starten

```bash
./gradlew :desktop:run          # App starten
./gradlew :core:test            # Tests der core-Schicht
./gradlew :desktop:packageDmg   # macOS-Installer (nur auf macOS)
./gradlew :desktop:packageMsi   # Windows-Installer (nur auf Windows, braucht WiX – lädt das Compose-Plugin selbst)
```

Installer landen unter `desktop/build/compose/binaries/main/`.

## CurseForge-API-Key

Wird **nie** ins Repo committet. Die App liest ihn aus

1. der Umgebungsvariable `CURSEFORGE_API_KEY`, oder
2. `modmanager.local.properties` im Projektroot (steht in `.gitignore`):
   ```properties
   curseforge.apiKey=...
   ```

## Pakku aktualisieren

```bash
cd pakku && git fetch && git checkout <tag-oder-commit> && cd ..
git add pakku && git commit -m "Bump Pakku"
```

Die Kotlin-Version in `gradle/libs.versions.toml` muss zu der in `pakku/gradle/libs.versions.toml` passen.
