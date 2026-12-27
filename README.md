# BTE — Android Text Editor

Version: **1.6** (project navigation and editable ZIP archives).

## Implemented in source
- Added an expandable multi-level project tree. Folders can be expanded and collapsed inline; nested folders remain visible together. Long-press a non-root item for rename/delete actions.
- Retained the existing project-folder picker, folder navigation, create/rename/delete operations and single-file opening.
- ZIP text/code entries can now be opened, edited in the editor and saved back into the original archive using the Save button.
- ZIP rewrite preserves other archive entries and their timestamps/comments while replacing only the selected entry.
- Added safety limits: source archive up to 64 MB, edited text entry up to 16 MB, and total expanded copied data up to 128 MB. ZIP entry preview remains limited to 2 MB.
- Version advanced to 1.6 / versionCode 7. GitHub Actions artifact is named `BTE_v1.6-debug-APK` and contains `BTE_v1.6-debug.apk`.

## Retained from earlier versions
- White editor surface, thick blinking orange caret, native vertical scrollbar styling.
- Open/Save, Undo/Redo, Find/Replace, Go to line, persistent Delete Line mode.
- Syntax highlighting, font/text-size settings, two-row action toolbar.
- Share/Open With integration, live word/character statistics, calculator, optional two-row internal keyboard, Backspace/Enter and Select control.

## Known limitations / pending verification
- ZIP write-back depends on the selected Android document provider granting write access and supporting truncating output streams. If the provider refuses writing, BTE reports an error; use a writable location/provider.
- ZIP archives are rewritten when saving; unusual archive metadata, digital signatures and compression settings are not guaranteed to be preserved. Keep a separate backup of important archives before editing.
- Binary ZIP entries are preserved as data but are not editable in the text editor.
- The FastKeysWork Select-key issue is a separate keyboard-project task and is not changed by this BTE release.
- Native scrollbar thumb dragging/smoothness, external Share/Open With flows, project-tree behavior and ZIP write-back need device testing.

## Build and test status
- Project archive structure and XML well-formedness were checked after packaging.
- No Android Gradle build, APK generation, emulator test or physical-device test is claimed: this environment has no configured Android SDK/Gradle installation.
- GitHub Actions is configured for all branch pushes and manual `workflow_dispatch`; a downloadable APK is available only after a successful workflow run.

## Build environment
Open the project root in Android Studio with JDK 17, Android Gradle Plugin 8.6.1, Gradle 8.7 and compile SDK 35.


## GitHub Actions build identification

Every push to any branch and every manual `workflow_dispatch` run builds the APK
from the exact checked-out commit. The artifact name and APK filename include
the app version, versionCode, GitHub run number, and short commit SHA. The
artifact also contains `build-info.txt` with the full commit and run details.
Download the artifact from the newest successful Actions run; do not reuse an
artifact from an older run. The workflow cleans the app build output before
assembling the APK.


## Build provenance

This project archive preserves app version 1.6 (versionCode 7). GitHub Actions
builds the exact pushed commit and names the APK artifact with version, versionCode,
run number, and short commit SHA. Each artifact also includes build-info.txt.
A successful workflow run is still required before an APK can be considered built.
