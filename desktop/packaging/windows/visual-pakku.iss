; Windows installer for Visual Pakku (Inno Setup 6), built by the release workflow from the
; jpackage app image (./gradlew :desktop:createDistributable).
;
;   iscc /DAppVersion=1.2.0 /DArch=x64 /DSourceDir=<app image> /DOutputDir=out visual-pakku.iss
;
; Per-user install (no admin prompt), so the in-app updater can update silently:
;   Visual-Pakku-<v>-windows-<arch>.exe /VERYSILENT /SUPPRESSMSGBOXES /NORESTART /RELAUNCH

#ifndef AppVersion
  #error AppVersion is required (/DAppVersion=1.2.0)
#endif
#ifndef Arch
  #define Arch "x64"
#endif
#ifndef SourceDir
  #error SourceDir is required (the jpackage app image folder)
#endif
#ifndef OutputDir
  #define OutputDir "out"
#endif

#define AppName "Visual Pakku"
#define AppExe "Visual Pakku.exe"
#define Here SourcePath

[Setup]
; Fixed: identifies the app across versions (upgrades replace, uninstall finds it).
AppId={{6F2C8B1E-4D3A-4E9B-B7A5-1C2D3E4F5A6B}
AppName={#AppName}
AppVersion={#AppVersion}
AppVerName={#AppName} {#AppVersion}
AppPublisher=Visual Pakku
AppPublisherURL=https://github.com/StaticFX/visual-pakku
AppSupportURL=https://github.com/StaticFX/visual-pakku/issues
AppUpdatesURL=https://github.com/StaticFX/visual-pakku/releases
VersionInfoVersion={#AppVersion}
VersionInfoProductName={#AppName}
DefaultDirName={autopf}\{#AppName}
DefaultGroupName={#AppName}
DisableProgramGroupPage=yes
DisableDirPage=auto
DisableReadyPage=yes
PrivilegesRequired=lowest
PrivilegesRequiredOverridesAllowed=dialog
OutputDir={#OutputDir}
OutputBaseFilename=Visual-Pakku-{#AppVersion}-windows-{#Arch}
SetupIconFile={#Here}\..\icon.ico
UninstallDisplayIcon={app}\{#AppExe}
UninstallDisplayName={#AppName}
WizardStyle=modern
WizardSizePercent=100
WizardImageFile={#Here}\wizard.bmp,{#Here}\wizard-2x.bmp
WizardSmallImageFile={#Here}\wizard-small.bmp,{#Here}\wizard-small-2x.bmp
WizardImageStretch=no
Compression=lzma2/max
SolidCompression=yes
#if Arch == "arm64"
ArchitecturesAllowed=arm64
ArchitecturesInstallIn64BitMode=arm64
#else
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
#endif
; Close a running Visual Pakku instead of asking to reboot.
CloseApplications=force
RestartApplications=no
SetupLogging=yes

[Languages]
Name: "english"; MessagesFile: "compiler:Default.isl"
Name: "german"; MessagesFile: "compiler:Languages\German.isl"

[CustomMessages]
english.WelcomeLabel2=This installs [name/ver] on your computer.%n%nVisual Pakku manages Minecraft modpacks built on Pakku. It doesn't need Java, it brings its own.
german.WelcomeLabel2=Hiermit wird [name/ver] auf deinem Computer installiert.%n%nVisual Pakku verwaltet Minecraft-Modpacks auf Basis von Pakku. Java wird nicht benötigt, es ist dabei.

[Tasks]
Name: "desktopicon"; Description: "{cm:CreateDesktopIcon}"; GroupDescription: "{cm:AdditionalIcons}"; Flags: unchecked

[InstallDelete]
; jpackage names jars with content hashes: remove the old version's files before copying the new ones.
Type: filesandordirs; Name: "{app}\app"
Type: filesandordirs; Name: "{app}\runtime"

[Files]
Source: "{#SourceDir}\*"; DestDir: "{app}"; Flags: ignoreversion recursesubdirs createallsubdirs

[Icons]
Name: "{autoprograms}\{#AppName}"; Filename: "{app}\{#AppExe}"
Name: "{autodesktop}\{#AppName}"; Filename: "{app}\{#AppExe}"; Tasks: desktopicon

[Run]
Filename: "{app}\{#AppExe}"; Description: "{cm:LaunchProgram,{#AppName}}"; Flags: nowait postinstall skipifsilent
; In-app updates run the installer silently and pass /RELAUNCH to start the new version afterwards.
Filename: "{app}\{#AppExe}"; Flags: nowait; Check: ShouldRelaunch

[Code]
function ShouldRelaunch: Boolean;
begin
  Result := WizardSilent and (Pos('/RELAUNCH', Uppercase(GetCmdTail)) > 0);
end;
