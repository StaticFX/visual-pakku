# Visual Pakku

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
- **Import-Wizard**: neue Packs aus einer Launcher-Instanz (Mods per Hash über Pakkus `detectProjects`,
  unbekannte Jars werden lokale Dateien) oder aus `.mrpack`/CurseForge-`.zip` (Pakkus Import, Overrides werden entpackt).
- **Änderungen laufen über einen Warenkorb**: auswählen → Review (Probelauf auf einer Kopie des Packs,
  exakter Datei-Diff) → Apply mit Live-Fortschritt → Commit & Push. Geschrieben werden genau die geprüften Dateien.
- **Sprache**: Englisch zuerst (`tr("English", "Deutsch")` direkt im Code), Deutsch in den Einstellungen umschaltbar.
- UI: subtiles Block-Game-Theme, Überschriften in Monocraft, Fließtext in Inter, Icons von Lucide (als ImageVectors in `theme/Icons.kt`), Lizenzen in `THIRD_PARTY_NOTICES.md`.
- Icons und Versionsnummern kommen aus der Modrinth-API und werden im App-Datenordner gecacht.
- **Pakku läuft auf einem eigenen Thread** (`PakkuSession`). Pakku ist für `runBlocking` in der CLI
  gebaut; seine Export-Regeln sind nicht thread-safe. Auf einem Multi-Thread-Dispatcher gingen beim
  `.mrpack`-Export Einträge verloren (Regressionstest: `SyncExportIntegrationTest`).
- **Sync** in Prism Launcher, CurseForge-App, Modrinth App, GDLauncher (Carbon und Legacy) oder einen beliebigen Ordner: erst Diff,
  dann schreiben. Visual Pakku merkt sich in `<Instanz>/.visualpakku/sync.json`, welche Dateien
  er verwaltet; fremde Dateien fasst er nie an. Ersetzte/entfernte Dateien landen in
  `.visualpakku/backup/<Zeit>/`. In der Instanz geänderte Configs werden nur auf Wunsch überschrieben.
- **Export** über Pakkus Profile (`.mrpack`, CurseForge `.zip`, Server-Pack). Im `.mrpack` steht pro
  Datei `env.client`/`env.server`, im Server-Pack fehlen Client-only-Mods, Resource Packs und Shader.
- Die Liste der geöffneten Packs liegt in `packs.json` im App-Datenordner
  (macOS: `~/Library/Application Support/Visual Pakku`, Windows: `%APPDATA%\Visual Pakku`).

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
NETWORK_TESTS=1 ./gradlew :core:test   # zusätzlich Tests gegen echte APIs inkl. Sync und Export
LOCAL_DISCOVERY=1 ./gradlew :core:test --tests '*LocalDiscoveryCheck*'  # zeigt gefundene Launcher-Instanzen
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
2. `visualpakku.local.properties` im Projektroot oder App-Datenordner (steht in `.gitignore`):
   ```properties
   curseforge.apiKey=...
   ```
3. In der App unter *Einstellungen* (gespeichert in `settings.json` im App-Datenordner)

## Git / GitHub

Jedes Pack kann mit einem GitHub-Repo verknüpft werden (Tab **Git**): neues Repo anlegen oder ein
leeres bestehendes verknüpfen, Änderungen committen, pullen und pushen. Über den Import-Wizard lassen
sich Packs aus GitHub klonen. Git läuft über JGit (kommt mit Pakku), ein installiertes Git ist nicht nötig.
Commits werden nie signiert (die gebündelte JGit-Version versteht z. B. `gpg.format = ssh` nicht).

Der Login nutzt den **GitHub Device Flow**. Dafür einmalig eine OAuth App anlegen:

1. github.com → Settings → Developer settings → OAuth Apps → *New OAuth App*
   (Homepage/Callback-URL beliebig, z. B. `http://localhost`)
2. In der App **Enable Device Flow** aktivieren
3. Die **Client-ID** (kein Secret nötig) in Visual Pakku unter *Einstellungen → GitHub* eintragen,
   oder per `VISUALPAKKU_GITHUB_CLIENT_ID` bzw. `github.clientId` in `visualpakku.local.properties`

Das Token liegt nur lokal in `settings.json` im App-Datenordner.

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
