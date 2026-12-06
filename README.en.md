# Star Rail Resolution Helper

[中文](README.md) | [日本語](README.ja.md) | English

Adjusts the 3D rendering resolution of Honkai: Star Rail (official China, Bilibili and Global versions) by editing the device configuration resource. Supports **root and Shizuku permissions**, and generates target sizes from the device's screen aspect ratio.

**Latest release: 1.6.0** · [Download signed APK](https://github.com/ayasa520/starrail-resolution/releases/download/v1.6.0/StarRailResolution-1.6.0.apk) · [Release notes](https://github.com/ayasa520/starrail-resolution/releases/tag/v1.6.0)

## Features

- Choose the China, Bilibili or Global version; the choice is remembered. Detection, apply, restart, undo and restore all act on the selected version.
- Root manager permission, Shizuku ADB permission and Shizuku root permission are supported, and the chosen method is remembered.
- Automatically reads each device's resolution tables and sets the highest grade of the default table and of the per-GPU tables.
- "In-game 120 FPS option" shows or hides the game's 120 FPS choice independently. The helper shows its state in the current device configuration; the actual frame rate is chosen in the game. Verified on Y900 with Global version 4.7.0.
- A continuous resolution slider and presets derived from the screen's long edge, with the full pixel size shown live.
- Resource verification, backup before changes, undo, original grade restore and recovery from interrupted writes.
- The interface is available in Chinese, Japanese (1.7.0 and later) and English (1.8.0 and later). When the device or app language is Japanese or English, the interface and the file helper's error messages use that language; other languages use Chinese. On Android 13 and later the per-app language setting is supported.

## Permission methods

| Method | Preparation | In the helper |
| --- | --- | --- |
| Root | Allow the helper in your device's root manager | Select "Root" and tap "Grant and detect" |
| Shizuku ADB | Install [official Shizuku](https://shizuku.rikka.app/download/) and start the service with wireless debugging or ADB from a computer | Select "Shizuku", tap "Grant and detect" and allow in the prompt |
| Shizuku root | Start the Shizuku service with root | Select "Shizuku", tap "Grant and detect" and allow in the prompt |

After connecting, the helper shows the permission state and the resource detection result. If the Shizuku service restarts, return to the helper and detect again.

On Android 17, the authorized app list of Shizuku 13.6.0 may be empty because the system app query API now returns `PackageInfoList`; see [Shizuku #2721](https://github.com/RikkaApps/Shizuku/pull/2721) for the upstream fix. The permission state, worker UID and resource detection result shown in the helper confirm the connection.

## Usage

1. Install the helper (the 120 FPS option needs 1.6.0 or later), choose China, Bilibili or Global under "Game version", then grant permission and detect as in the table above. Before the first use, let the selected game finish initializing its resources.
2. In the game, set "Resolution" to the highest available grade; depending on the device there are four or five grades. Keep other quality and frame rate settings as you like.
3. Return to the helper and drag the slider anywhere from 720 to the current screen's long edge (screens whose long edge is under 720 use their own long edge). Presets are generated as ratios of the current screen's long edge, and the slider and selection stay in sync. "Long edge × short edge" is shown live above the slider, with the short edge calculated from the screen ratio. Then tap "Apply resolution and restart game". Dragging and tapping presets only stage a target; the game is exited and restarted only when you tap apply.
4. To use 120 FPS, tap "Show 120 FPS option and restart", then select 120 in the game under Graphics → FPS. The option can also be hidden independently. Frame rate and resolution are written separately and both can be undone.
5. To undo, tap "Undo last change". To write back the resolution saved before the first change, tap "Restore original resolution grade". Restoring also makes a backup and restarts the game.

| Y900 preset example | Expected 3D size (3840 × 2560 screen) |
| --- | --- |
| 1620 (official grade) | 1620 × 1080 |
| 2160 | 2160 × 1440 |
| 2560 | about 2560 × 1707 |
| 2880 | 2880 × 1920 |
| 3200 | about 3200 × 2133 |
| 3840 (native) | 3840 × 2560 |

Preset long edges are 42.1875%, 56.25%, 2/3, 3/4, 5/6 and 100% of the screen's long edge, clamped to the slider range with duplicates removed. After tapping a preset you can still drag freely, and the slider never snaps back to a preset; a custom position does not highlight any preset by mistake. The interface shows full pixel sizes instead of mixing "K" and "p" names. Sizes are configured targets and formula estimates, not runtime measurements inside the process; engine alignment may differ by about one pixel. Whether the frame rate is stable must be checked in real scenes.

Supports the official China version `com.miHoYo.hkrpg`, Bilibili version `com.miHoYo.hkrpg.bilibili` and Global version `com.HoYoverse.hkrpgoversea`. When several are installed, switch under "Game version"; each switch re-reads the selected version's configuration and verification result. Since 1.5.0 there is no restriction by GPU model or fixed screen size: every explicit resolution table in the configuration is walked and the last grade of each table is changed. Current real resources contain the four-grade `Default` table and the five-grade `Adreno VeryHigh` and `Mali VeryHigh` tables. Device configurations without their own resolution table are covered by the default table, and new table names need no GPU allowlist. When adjusting resolution, GPU matching only selects the preview table shown in the interface. Resolution operations write only the highest grade of each table. Frame rate operations update `Support120FPS` of the profiles matching the current GPU. When a field is added, equivalent GPU match expressions are merged so the entry keeps its fixed length; detection verifies before writing that the current resources support the operation.

There is no restriction on the game version. Each detection parses the current resource manifest, fully decodes the device configuration and tries to authenticate the current official resource pack. After a game hotfix, the resolution can be changed as long as the configuration can be located and fully decoded. If a system resolution override is active, the current effective size is used and the physical size and override are recorded; system settings are not changed. If the configuration contains unrecognized fields or a target value cannot keep the field's encoded length, writing stops and the exact reason is recorded. Regression testing on real hardware uses Y900; configuration editing for other GPUs is covered by unit tests with real resources, but in-game behavior has not been verified device by device.

Shizuku supports ADB mode (UID 2000) and root mode (UID 0) and performs file operations through the official UserService. ADB mode checks the actual read and write permissions of the resource directory and the original file, and finishes these checks before stopping the game. If permission is denied or the service is interrupted, diagnostics are shown; the helper never switches to `su` automatically. ADB mode does not read the game's private preference file, so the interface asks you to confirm the highest resolution grade in the game. Both permission methods share the same verification, backup, undo and restore flow. For the privilege differences, see the [Shizuku developer notes](https://github.com/RikkaApps/Shizuku-API#differences-of-the-privilege-between-adb-and-root).

## How it works and what it changes

`BakedConfig/Config/Device/Android.bytes` contains the GPU-specific resolution target tables. This device matches `Adreno VeryHigh`. In normal landscape full screen, the analyzed code uses:

```text
scale = clamp(min(targetWidth / screenWidth, targetHeight / screenHeight), 0.1, 1)
```

The internal 3D size is about the screen size multiplied by this ratio. The original highest grade's 2160 × 1080 target rectangle therefore corresponds to a 1620 × 1080 internal 3D image on a 3840 × 2560 screen. Since 1.5.0 the user's chosen long edge and a short edge calculated from the screen ratio are written directly; for example the native grade on Y900 writes 3840 × 2560. A fixed 2:1 target rectangle is no longer used, so ultrawide phones, 4:3 and near-square screens are calculated from their own ratio. Higher resolutions increase the rendering load.

The APK modifies only the device configuration resource. UI output size, tablet resolution and density, desktop layout and other game quality settings are outside the written range. It does not inject into or hook the game, does not touch game process memory and has no network permission. Modifying game resources may still trigger the game's own resource checks or account detection, so zero risk cannot be guaranteed; the program does not bypass any check.

## Locating and writing

- Parses the current `DesignV_*.bytes` manifest and finds the device configuration by a verified path hash; resource pack file names, offsets and lengths are not hard-coded.
- Fully deserializes the device configuration and records the byte range of each actual field. The official configuration is authenticated with the whole-pack MD5 of the current manifest; a modified pack is first virtually restored at its highest-grade fields and then authenticated.
- When applying, every explicit `renderResolutions` table is walked, the highest grade is located by the actual number of grades in each table, and only that grade's width and height are replaced, keeping entry and pack lengths unchanged.
- Tapping apply stops the game and records the original entry, target entry, whole-pack MD5 before and after, offset, size and operation type.
- A complete temporary copy is made next to the original pack and verified. Root uses an atomic replacement in the same directory that keeps permissions and owner. ADB cannot set a new file's owner back to the game UID, so it keeps the original file's inode and synchronously writes only the smallest fixed-length range containing the resolution difference, with a full backup before writing and full-file verification after; on I/O failure the original entry is restored and verified.
- The complete written file is verified again, then the game is cold-started in full screen. ADB fixed-length writes lack the power-loss guarantee of an atomic rename; the next detection recognizes the newest unfinished record, stops the game and restores the original entry after full verification confirms the rest of the content matches, keeping the interrupted content. Older failed records never overwrite later completed operations.

The root method calls the APK's own `RootMain` through a separate `app_process`; the Shizuku method calls the same file helper through a separate UserService. Neither path attaches to, injects into or debugs the game process.

## Backup and undo

Backups are separated by game version:

| Game | Backup directory |
| --- | --- |
| Global | `Download/StarRailResolution` (historical directory kept) |
| China | `Download/StarRailResolution/com.miHoYo.hkrpg` |
| Bilibili | `Download/StarRailResolution/com.miHoYo.hkrpg.bilibili` |

Even when several versions use the same resource pack hash, undo and restore read only records from their own directory.

- For each resource pack generation, a complete pre-write copy and its checksum are kept on the first write. An authenticatable official entry is also saved as `official-entry-<pack MD5>.bytes`.
- Restore reads the grades saved before the first apply and writes them back, by table name, to the highest grade of the matching table in the current configuration. This backup also works after game hotfixes and does not need to match the current official pack MD5. Without an apply backup, the earliest kept official entry or an authenticatable current official configuration is used.
- Every change, undo and restore of the original grade creates its own `revert <timestamp>` directory with the entries before and after and a detailed JSON record.
- Undo requires the current whole-pack MD5 to match the result of the most recent operation, so changes from game updates or other operations are not overwritten.
- If the process is interrupted after a successful atomic replacement but before the operation record is written back, the next detection restores that operation's undo record from the whole-file MD5.
- Uninstalling the APK does not delete the backups in Download. Backups contain only resource data and graphics change records, with no account saves or SDK telemetry.

## Source layout

- `core/GameTarget.java`: allowed game packages, resource directories, preference files and backup namespaces.
- `core/ResourceManifest.java`: resource manifest and entry location.
- `core/ProfileConfig.java`: full configuration decoding, recognition of historical configurations and fixed-length field edits.
- `core/VerifiedProfile.java`: compatibility authentication against the current resource pack, saving each generation's original configuration and recognizing earlier changes.
- `core/ResolutionSpec.java`: resolution conversion and input bounds.
- `core/ScreenGeometry.java`: reads the current effective display size and physical size, keeping diagnostics of system overrides.
- `core/FileAccessProbe.java`: verifies directory create, sync and atomic rename permissions before writing.
- `core/ResourceTransaction.java`: persistent backup, full-file verification and commit strategy.
- `core/InPlaceEntryCommitter.java`: owner-preserving fixed-length writes for ADB, rollback on failure and recovery of interrupted entries.
- `core/Text.java`: switches messages between Chinese, Japanese and English for the privileged process, which cannot read Android resources.
- `RootMain.java`: version and device checks, file permissions, stopping and starting the game, rollback operations.
- `RootGateway.java`: calls between the interface and the separate root file helper.
- `PrivilegedGateway.java`, `ShizukuGateway.java`, `ShizukuFileService.java`: common operation interface and the Shizuku UserService connection and cleanup.
- `MainActivity.java`: continuous resolution slider, live long edge × short edge, current configuration, restore and copyable diagnostics.

## Build

Requires JDK 17 or later, Android SDK 36 and Android Gradle Plugin 9.2.1, which Gradle fetches automatically.

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease :app:lintRelease
```

You can also use the aapt2 from the SDK; replace the path with your actual installation:

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease :app:lintRelease \
  -Pandroid.aapt2FromMavenOverride="$ANDROID_SDK_ROOT/build-tools/36.1.0/aapt2"
```

The APK is written to `app/build/outputs/apk/release/`. When `signing/keystore.properties` (ignored by git) exists, or the environment variables `STAR_RAIL_SIGNING_STORE_FILE`, `STAR_RAIL_SIGNING_STORE_PASSWORD`, `STAR_RAIL_SIGNING_KEY_ALIAS` and `STAR_RAIL_SIGNING_KEY_PASSWORD` are set, a signed `app-release.apk` is produced; otherwise an unsigned `app-release-unsigned.apk`. `keystore.properties` contains `storeFile` (relative to `signing/`), `storePassword`, `keyAlias` and `keyPassword`. Sign every build with the same key so it can update the installed app; an APK signed with a different key cannot replace it. The signing key is not included in the repository.

## Verification

Automated tests use copies of real configurations and manifests to check resource location, exact SHA-256 agreement after three ADB edits, rejection of truncated and abnormal data, replacement across hash buffers, whole-pack restore, rejection of stale input, and that the original file is kept when backup or rename fails. See [docs/VALIDATION.md](docs/VALIDATION.md) for the release validation summary and [CHANGELOG.md](CHANGELOG.md) for version notes. Local device logs and rollback backups are not included in the repository.

`ShizukuIntegrationTest` is a separate device test entry point. Install the helper and a test APK signed with the same certificate, grant Shizuku permission in the helper, then run `adb shell am instrument -w -r com.androplus.starrailresolution.test/io.rikka.starrailresolution.ShizukuIntegrationTest`. It detects resources through the real Shizuku Binder, verifies the worker UID and tests backup, change and restore on a separate temporary file, comparing the whole-file MD5 of the real game resources before and after. Add `-e gamePackage com.miHoYo.hkrpg` to test the China version or `-e gamePackage com.miHoYo.hkrpg.bilibili` to test the Bilibili version; the Global version is tested by default.

Device validation only reads the real game configuration through the separate file helper and runs transactions on separate test files; the running game does not need to be modified or stopped during testing.
