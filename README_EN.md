# WTM_VP

[简体中文](README.md) | [English](README_EN.md)

WTM_VP is an Android voice pack manager for War Thunder Mobile, using Shizuku to apply `.bank` resource files from ZIP archives to the game directory and restore the original files when needed

## Features

- **Import voice packs**: Import ZIP archives through the Android system file picker, with support for selecting multiple archives at once
- **Extract supported resources**: Extract only `.bank` files, preserve their relative directory structure, and automatically handle supported common wrapper directories
- **Manage voice packs**: Rename individually imported packs, use ZIP filenames as names during batch imports, and select or delete imported packs
- **Apply voice packs**: Use the Shizuku privileged service to copy the selected pack into the game's `files/sound` directory
- **Back up original files**: Back up matching game files before overwriting them, and restore the originals before switching to another pack
- **Restore default resources**: Remove files written by the active pack and restore original files according to the backup manifest
- **Automate operations**: Apply the selected pack after a configurable delay when the game starts, and restore default resources when the game exits
- **Background monitoring**: Monitor the game from a foreground service running in a separate process and display the current Shizuku connection status
- **Runtime logs**: View app logs, Logcat output, and crash reports, with support for exporting a log archive
- **Appearance and language**: Supports Simplified Chinese, English, system language, light mode, dark mode, system theme, and Material You dynamic color
- **Background assistance**: Optionally hide the app from Recents or use a transparent overlay to assist background operation

## Requirements

- Android 7.0 (API 24) or later
- War Thunder Mobile installed
- [Shizuku](https://shizuku.rikka.app/) installed and running, with permission granted to WTM_VP
- The game package name must be `com.gaijingames.wtm`
- Notification permission is recommended when background monitoring is enabled
- Overlay permission is required only when the transparent overlay assistance is enabled

> WTM_VP uses Shizuku to inspect the game process and access the game directory. and does not need to obtain Root access itself; Shizuku must be running and authorized

## Usage

### Step 1: Set up Shizuku

Install and start Shizuku, then grant WTM_VP permission from Shizuku's app management screen

For installation and startup instructions, see the [official Shizuku documentation](https://shizuku.rikka.app/)

### Step 2: Import voice packs

1. Open WTM_VP and find the voice pack management section on the home screen
2. Tap the import button and select one or more ZIP archives in the system file picker
3. For a single archive, you can edit the voice pack name; batch imports automatically use each ZIP filename as the pack name
4. After importing, select the pack you want to use from the voice pack list

Only `.bank` files are extracted, while other files in the ZIP archive are ignored; make sure the archive contains valid game voice resources and preserves the expected directory structure

### Step 3: Apply a voice pack

1. Make sure Shizuku is running and WTM_VP has been granted permission
2. Launch War Thunder Mobile and wait until it has fully reached the main menu
3. Return to WTM_VP and select the voice pack to apply
4. Tap the apply button and wait for the file operation to finish

Make sure the game has fully reached the main menu before applying a pack, and do not apply a pack while the game is starting or loading resources; the app backs up matching original files in its app-specific data directory before applying the pack

### Step 4: Restore the default voice resources

It is recommended to exit the game before tapping the restore button; the restore operation removes files written by the current pack and puts the backed-up original files back into the game directory

You can also enable either of the automation options on the home screen:

- **Restore defaults when the game exits**: Automatically restore the original resources after the game is detected as stopped
- **Apply the selected pack when the game starts**: Wait for the configured delay after the game is detected as running, then apply the currently selected pack. The delay can be set from 1 to 3600 seconds

Automation depends on Shizuku and the background monitoring service. Grant the required permissions according to your device's background activity policies and choose an appropriate startup delay

## Data and Safety Notes

- **Do not clear WTM_VP app data or uninstall the app while a voice pack is applied**. Original file backups are stored in the app data directory and may be lost when app data is cleared or the app is uninstalled
- Restore the default voice resources and confirm that the operation succeeds before uninstalling WTM_VP
- It is recommended to restore resources manually after exiting the game
- Hiding the app from Recents and the transparent overlay are background assistance options, not guarantees that Android will never terminate the app
- Game detection, applying, and restoring require Shizuku to be running, authorized, and connected
- WTM_VP processes only `.bank` files in ZIP archives and does not import other resource file types

## Logs and Bug Reports

Open the runtime log screen from the home page to view:

- App logs
- Logcat logs
- Crash history
- The latest crash report

Logs are stored in the app-specific external files directory under `logs`, usually at:

```text
/Android/data/<application-id>/files/logs/
```

When reporting an import, apply, restore, or background monitoring issue, export `WTM_VP_logs.zip` from the log screen and attach it to the report whenever possible

## Build from Source

### Build Environment

- JDK 17
- Gradle 9.0.0 (Gradle Wrapper is included)
- Android Gradle Plugin 8.13.0
- Android SDK Platform 36
- Android Build Tools 35.0.1

### Common Commands

Run the following commands from the project root:

```bash
# Build a Debug APK
./gradlew assembleDebug

# Build a Release APK
./gradlew assembleRelease

# Print the generated version information
./gradlew printVersionInfo

# Check the signing configuration
./gradlew checkSigningConfig
```

On Windows, replace `./gradlew` with `gradlew.bat`

### APK Output

APK filenames use the following format:

```text
WTM_VP-{ABI}[-debug]-v{versionName}({versionCode}).apk
```

ABI splits are not enabled, so the ABI identifier is `universal`, and Debug APKs use a separate `.debug` application ID suffix

### Signing Configuration

For local builds, put your keystore file in the `key/` directory at the project root and create `key/keystore.properties`:

```properties
storeFile=xiaohao-app-key.keystore
storePassword=your-keystore-password
keyAlias=your-key-alias
keyPassword=your-key-password
```

Set `storeFile` to the actual keystore filename inside `key/`; when a valid configuration is present, both local Debug and Release builds use that keystore, otherwise Debug builds use the default Android Debug signing key while Release builds fail because a signing configuration is required

For GitHub Actions, configure the following Secrets for Release signing:

| Secret | Description |
| --- | --- |
| `KEYSTORE_BASE64` | Base64-encoded keystore file |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias |
| `KEY_PASSWORD` | Key password |

The CI workflow builds a Debug APK on every Push, on Pull Requests targeting `main`, or when manually triggered; the Release workflow builds a Release APK when a `v*` tag is pushed or the workflow is manually triggered, and build artifacts are uploaded to GitHub Actions

For more details about versioning and signing, see [BUILDING.md](BUILDING.md)
