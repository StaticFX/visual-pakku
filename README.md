# ModManager

Desktop-App (macOS/Windows) zum Verwalten von Minecraft-Mods und -Modpacks – **kein Launcher**.
GUI auf Basis von [Pakku](https://github.com/juraj-hrivnak/Pakku), unterstützt Modrinth und CurseForge.

## Struktur

```
pakku/    Git-Submodule, per Gradle Composite Build eingebunden (includeBuild)
core/     Kapselt Pakku vollständig (die UI sieht keine Pakku-Typen)
desktop/  Compose-Multiplatform-Desktop-App
samples/  Beispiel-Pack (mit der Pakku-CLI erzeugt) zum Ausprobieren
```

### Hinweise zur Architektur

- Pakku arbeitet mit einem **globalen** Working Directory (`workingPath`). Alle schreibenden
  Pakku-Operationen laufen deshalb über `PakkuSession.withPack(dir) { … }` (Mutex, nacheinander).
  Lesen nutzt Pakkus pfadexplizite Reader und braucht die Sperre nicht.
- Pakku hat keine Suche: `PlatformSearch` fragt Modrinth (öffentlich) und CurseForge (nur mit Key)
  direkt ab. Hinzugefügt wird danach über Pakku, mit einer Vorschau inkl. Abhängigkeiten
  (`PakkuProjectInstaller`: erst planen, dann exakt diesen Plan schreiben).
- Icons und Versionsnummern kommen aus der Modrinth-API und werden im App-Datenordner gecacht.
- Die Liste der geöffneten Packs liegt in `packs.json` im App-Datenordner
  (macOS: `~/Library/Application Support/ModManager`, Windows: `%APPDATA%\ModManager`).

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
./gradlew :desktop:test         # rendert die UI offscreen nach desktop/build/screenshots/
NETWORK_TESTS=1 ./gradlew :core:test   # zusätzlich Tests gegen echte APIs (Modrinth, Loader-Metadaten)
./gradlew :desktop:packageDmg   # macOS-Installer (nur auf macOS)
./gradlew :desktop:packageMsi   # Windows-Installer (nur auf Windows, braucht WiX – lädt das Compose-Plugin selbst)
```

Installer landen unter `desktop/build/compose/binaries/main/`.

## CurseForge-API-Key (optional)

Die App ist **Modrinth-first** und funktioniert ohne Key vollständig für Modrinth-Packs.
Mods, die es nur auf CurseForge gibt, kommen als „Lokale Datei“ ins Pack (`.pakku/*-overrides/`).
Mit Key werden CurseForge- und Multiplatform-Packs freigeschaltet.

Der Key wird **nie** ins Repo committet. Reihenfolge:

1. Umgebungsvariable `CURSEFORGE_API_KEY`
2. `modmanager.local.properties` im Projektroot oder App-Datenordner (steht in `.gitignore`):
   ```properties
   curseforge.apiKey=...
   ```
3. In der App unter *Einstellungen* (gespeichert in `settings.json` im App-Datenordner)

## Beispiel-Pack

`samples/demo-pack` ist ein echtes Pakku-Pack (Fabric 1.21.1, Modrinth) mit Client-, Server- und
Beide-Mods, Abhängigkeiten, einem Resource Pack und einem Shader. In der App über „Pack öffnen …“
auswählen.

## Lizenz

EUPL-1.2, wie Pakku. Siehe [LICENSE](LICENSE).

## Pakku aktualisieren

```bash
cd pakku && git fetch && git checkout <tag-oder-commit> && cd ..
git add pakku && git commit -m "Bump Pakku"
```

Die Kotlin-Version in `gradle/libs.versions.toml` muss zu der in `pakku/gradle/libs.versions.toml` passen.
