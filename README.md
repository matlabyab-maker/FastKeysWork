# BTE — Android Text Editor

Version: **1.7** (internal keyboard, line-number gutter and editor navigation refinements).

## Changes in 1.7
- Added an in-app Persian/English keyboard with a language toggle, Shift, Space, Backspace, Enter, selection key, and a dedicated numeric row.
- Disabled the Android system soft keyboard when the in-app keyboard is used, so tapping the editor does not summon the device keyboard.
- Added visible labels to the keyboard's functional keys.
- Moved Share and Calculator from the top bar into the two bottom action rows; all bottom actions use equal-width buttons.
- Combined the filename and text statistics into one two-part top strip, 20dp high, with 17sp text.
- Restored a dedicated left line-number gutter, synchronized vertically with the editor. Numbers that are part of the document content are intentionally not rewritten or deleted.
- Added distinct syntax colors for proxy labels/addresses, URLs, file extensions and format terms.
- Added touch dragging in the editor's right-edge scrollbar zone as a fallback for scrolling by thumb.

## Retained features
- Project tree and editable ZIP text entries.
- White editor, orange caret, syntax coloring, Undo/Redo, Find/Replace, Go to line, Delete Line, Share, calculator and settings.

## Verification status
- Source and resource files were updated and XML parsing is checked.
- Android Gradle build, APK generation and physical-device testing have not been run in this environment. In particular, Persian key placement, line-number alignment on wrapped lines, and scrollbar dragging require on-device verification.
- The line-number gutter counts logical text lines; visual alignment can differ for wrapped long lines.
- Android system keyboard suppression is applied to the main editor. Dialog text fields may still use the system keyboard by design.

## Build
Open the project root in Android Studio with JDK 17, Android Gradle Plugin 8.6.1, Gradle 8.7 and compile SDK 35. GitHub Actions builds on branch pushes and manual `workflow_dispatch`.
