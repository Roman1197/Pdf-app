# PDF App

A personal, offline PDF editor for Android and iOS, built with Kotlin Multiplatform and Compose
Multiplatform: sign documents with saved signatures, fill PDF forms (Hebrew and Russian included),
and turn photos into PDFs. No cloud, no accounts. Files and signatures stay on the phone.

The design is in the [PDF App design doc](https://claude.ai/artifact/RBvVmEG7rZj5Pn3GjmM71N).

## Install on your phone

Every push to `main` builds the app and publishes it here (no GitHub login needed):

**https://github.com/Roman1197/Pdf-app/releases/download/latest/pdf-app.apk**

Open the link on the Android phone, then open the downloaded file. The first time, Android asks you
to allow installs from your browser. Later builds install over the previous one.

This is a debug build signed with the shared key in `androidApp/ci-debug.keystore`. Before signatures
are stored on the device (M3), switch the download to a release build signed with a private key
(the `ANDROID_KEYSTORE_*` secrets below).

## Status: M0, skeleton and engine spike

| Milestone | What | State |
|---|---|---|
| M0 | Modules, CI with APK, `PdfEngine` interface, engine spike | this PR |
| M1 | Viewer: open from Files/Share, render, thumbnails, recent files, save a copy, share | next |
| M2 | Photos to PDF, camera scan | |
| M3 | Signatures: draw/photo/type, encrypted vault, place on page | |
| M4 | Forms: fill in overlays, save editable or flattened | |
| M5 | Pages and markup | |
| M6 | Polish: app lock, compression, themes, iOS distribution | |

## Modules

| Module | Targets | What's inside |
|---|---|---|
| `composeApp` | Android library, iOS framework | Shared Compose UI (Home screen, Clean paper theme), bundled handwriting fonts |
| `androidApp` | Android app | Thin shell: `MainActivity`, manifest, backup rules |
| `iosApp` | Xcode | SwiftUI entry point hosting the Compose UI |
| `core:model` | JVM, iOS | Page IDs, `EditOp`, edit session with undo/redo, coordinate maths, form model |
| `core:pdf` | JVM, iOS | `PdfEngine`/`PdfDoc` interfaces, `SafeSave` (verified overwrite), `SavePolicy` |
| `core:signatures` | JVM, iOS | Signature model, stroke smoothing, `SignatureVault` interface, handwriting styles |
| `core:data` | JVM, iOS | Recent files |
| `core:files` | JVM, iOS | Picker and Share interfaces |
| `spike:pdfbox` | JVM | `PdfEngine` implemented on Apache PDFBox 2.0 (same API as PdfBox-Android 2.0.27) |

Since AGP 9, a Kotlin Multiplatform module can't also be an Android application, so the Android app is
the separate `androidApp` module (the design doc had one `composeApp`). The `core` modules are plain
KMP (JVM + iOS) for now; the Android app uses their JVM build. Each one gets an Android target when
its platform code lands (PdfBox-Android in M1, the Keystore vault in M3).

## Decisions made while building M0

These came out of reviewing the design doc and are now in the code:

1. **Stable page IDs.** Every page gets a `PageId` when the document is opened, and every inserted page
   gets a new one. All `EditOp`s refer to pages by ID, not by number, so deleting or moving pages never
   sends a signature to the wrong page, and undo/redo stay correct. See `core/model/.../Pages.kt`.
2. **Coordinates handle offset boxes and `/Rotate`.** `PageTransform` maps screen pixels to PDF user
   space relative to the visible box (CropBox clipped to MediaBox, which often doesn't start at 0,0) and
   for all four rotations. Stamps are stored as centre + size + rotation, so they come out upright on
   rotated pages. Covered by `GeometryTest` and by rendering real PDFs in `PdfBoxEngineTest`.
3. **Overwrite keeps a backup until the write is verified.** SAF overwrite truncates the file first, so
   it isn't atomic. `SafeSave.overwrite` validates the new PDF, copies the original into private storage
   and checks it by SHA-256, records it in a crash-safe journal, writes, reads back and compares, and
   only then deletes the backup. On failure it restores the original. If that fails too, it keeps the
   backup and offers it again on the next start.
4. **On Android, Save as is the normal save path.** A file opened through SAF or Share gives no right to
   create a sibling file, so the Save button opens the create-document picker pre-filled with
   "name (signed).pdf". Overwrite is a separate, explicit choice. See `SavePolicy`.
5. **Signatures are excluded from backups.** `signatures/` (and the save backups and working copies) are
   excluded in `data_extraction_rules.xml` and `backup_rules.xml`. On iOS the vault folder will be
   marked `isExcludedFromBackup` (M3). A new phone starts with an empty signature library, by design.
6. **Handwriting fonts cover Hebrew and Cyrillic.** Each typed-signature style is a font list tried per
   character: Casual (Caveat + Gveret Levin), Script (Marck Script + Gveret Levin) and Marker
   (Amatic SC, which covers all three scripts). All are OFL from Google Fonts.
   `HandwritingFontsCoverageTest` checks the font files themselves.

## Engine spike findings (PDFBox path)

`spike:pdfbox` runs in CI and writes its PDFs to the `spike-output` artifact. You can open them on a phone.

- Hebrew and Russian form values fill correctly and survive flattening. PDFBox doesn't reorder
  right-to-left text, so the appearance is drawn in visual order (ICU Bidi) while `/V` keeps the
  logical text.
- **A form field uses exactly one font**, so the font has to cover every script a value can mix.
  Noto Sans Hebrew has no digits or Latin, so "ת.ז. 123456789" fails with it. Open Sans covers Hebrew,
  Cyrillic and Latin in one static file and works. The design doc's Noto pair needs this change.
- Stamps land exactly where the overlay showed them on pages with offset MediaBox/CropBox and every rotation.
- Page delete/move/rotate/insert by ID, password-protected files and photos to PDF work.

Still to do for M0: the same spike on a device with KitePDF 0.15.0 and with PDFKit, using a real
form, before choosing the engine.

## Building

- Tests: `./gradlew :core:model:jvmTest :core:pdf:jvmTest :core:signatures:jvmTest :spike:pdfbox:test`
- Android APK: `./gradlew :androidApp:assembleDebug` (CI uploads it as the `pdf-app-apk` artifact)
- iOS: open `iosApp/iosApp.xcodeproj` in Xcode on a Mac and run.

Release APKs are signed in CI when these secrets are set: `ANDROID_KEYSTORE_BASE64`,
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`. A `v*` tag also publishes a
GitHub Release.

The repo is public: never commit keystores, private test PDFs (`samples/private/` is ignored) or
signature images.

## Licenses

Bundled fonts are under the SIL Open Font License; see `licenses/fonts/`. The Android launcher
icon and Xcode project come from JetBrains' Apache-2.0 KMP-App-Template.
