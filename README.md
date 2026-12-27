# BTE — Android Text Editor

Version: **1.5** (editor usability and integration update).

## Implemented in source
- Removed the line-number gutter completely; the gutter numbers and punctuation are no longer part of the editing surface or saved document. Go to line remains available without visible line numbers.
- Replaced the previous reserved blank right-side area with a narrow real scrollbar inset. The editor uses Android's native vertical scrollbar with a thicker orange thumb and no custom line-number view. Smoothness and thumb dragging still require device verification.
- Added a continuous 0–100 text-size slider.
- Added Android Open With/Share input handling for text SEND and VIEW intents, plus outgoing Share for the current file or unsaved text.
- Removed the BTE title/header box.
- Added live total/selected/unselected word and character counters.
- Added a two-row optional built-in QWERTY keyboard, with independent Backspace and Enter keys; its visibility is controlled in Settings.
- Added a basic arithmetic calculator supporting parentheses and +, -, *, /. Results can be inserted into the editor.
- Added a two-tap Select key to the built-in keyboard: first tap records the starting cursor position; after moving the cursor, the second tap selects the range.
- Added settings to adjust the height of both bottom action rows.
- Added compact icon glyphs to the action buttons.
- Retained project folder management, ZIP read-only preview, Undo/Redo, Find, Replace, syntax colors, font settings, Open/Save and persistent Delete Line mode.

## Not yet verified / not implemented
- FastKeysWork's separate Select-key behavior is not modified in this BTE package; it remains a separate keyboard-project change. Its current source toggles shift-selection mode on/off, but the reported device issue needs confirmation against the running keyboard.
- The two-tap Select workflow has not been changed because the intended meaning of the first and second tap (start/end selection versus enable/disable arrow-selection mode) is not unambiguous.
- Native scrollbar dragging, smooth scrolling, Share/Open With behavior across external apps, keyboard resizing and calculator behavior need Android-device testing.
- ZIP entries remain read-only; advanced encoding and large-file support remain pending.

## Build and test status
XML files were parsed successfully and the archive layout was inspected. A Gradle executable / Android SDK is not available in this environment, so **no Gradle build, APK, emulator test or physical-device test is claimed**. The GitHub Actions workflow builds the debug APK on all branch pushes and manual dispatch, but the APK exists only after a successful workflow run.

## Build
Open the project root in Android Studio with JDK 17, Android Gradle Plugin 8.6.1, Gradle 8.7 and compile SDK 35.

## GitHub Actions artifact
A successful run uploads **BTE_v1.5-debug-APK**, containing `BTE_v1.5-debug.apk`.


## GitHub Actions build identity

The Android Build workflow runs on pushes to every branch and can also be started
manually with workflow_dispatch. Each successful run creates an APK artifact whose
name includes the app version, versionCode, GitHub run number, and short commit SHA.
The artifact also includes build-info.txt with the full commit, branch, run, and
build timestamp. Download the artifact from the newest successful run; do not reuse
an artifact from an earlier run.

This workflow change does not claim that a new APK has already been built. A new
GitHub Actions run must complete successfully after these files are committed.
