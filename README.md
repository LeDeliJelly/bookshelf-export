# Bookshelf Export

Personal Android companion build with **Download PDF** and **Download EPUB** buttons on library cards and inside the reader. Exports are saved to **Downloads / Bookshelf Export**. Keep the reader open until export completes.

This repository contains the Java exporter, ARM64 native adapter, APK patch/build script, regression checks, and EPUB verification script. Reader inputs, downloaded books, account state, signing keys, generated APKs, and development screenshots stay in local ignored directories.

## Compatibility

The tested reader is Bookshelf Android **11.4.2**, version code **34437**, on an ARM64 Samsung S11. The clone package is `local.yul.bookshelfexport` and requires Android 10 or later. The working APK uses Android's debuggable application flag. PDF offsets are pinned to LearnKit SHA-256 `42e88d304823c743115374463e0a4cdd8965c4adba037a458e0307452cb748ff`.

Supported input kinds are `pdfbook` and `epubbook`. EPUB export uses the original OPF when available. Its fallback rebuilds package metadata and navigation from NCX plus linked publication resources. Other input kinds produce an unsupported-format message. See [VERIFICATION.md](VERIFICATION.md) for the tested books and remaining limitations.

## Local build inputs

Supply a locally obtained copy of the tested reader APK and its ARM64 split. Merge the splits with APKEditor 1.4.9 if necessary, then decode the merged APK using apktool 3.0.3 into `app-v2/`.

```sh
java -jar tools/apktool_3.0.3.jar d bookshelf-merged.apk -o app-v2
```

The decoded directory must include the ARM64 native libraries, the original resources, and the `smali_classes2/com/vitalsource/` reader classes. The build script applies the package, callback, lifecycle, and export-button patches.

Provide Java, clang with AArch64 support, lld, zip, Android API 36's `android.jar`, ECJ, and Android build tools containing `aapt2`, `d8`, `zipalign`, and `lib/apksigner.jar`. Put ARM64 Android `libc.so` and `libdl.so` link inputs in `tools/android-libs/`, or set `ANDROID_NATIVE_LIBS` to their directory. The tested inputs were copied from the tablet's Android runtime.

The following environment variables override local paths.

| Variable | Input |
| --- | --- |
| `BOOKSHELF_DECODED_APP` | Decoded reader directory, default `app-v2/` |
| `ANDROID_BUILD_TOOLS` | Android build-tools directory |
| `ANDROID_JAR` | API 36 `android.jar` |
| `ECJ_JAR` | Eclipse compiler JAR |
| `APKTOOL_JAR` | apktool JAR, default `tools/apktool_3.0.3.jar` |
| `ANDROID_NATIVE_LIBS` | ARM64 Android libc/libdl directory |
| `BOOKSHELF_SIGNING_KEY` | Existing signing keystore, default `v2/development.keystore` |

The original laptop SDK paths remain fallbacks for `ANDROID_BUILD_TOOLS`, `ANDROID_JAR`, and `ECJ_JAR`. Set these explicitly on another machine.

```sh
python3 v2/build.py
```

The signed APK is written to `dist/bookshelf-export.apk`. Preserve the existing signing keystore locally to install compatible updates over the already installed app. A fresh key creates a different signing identity. The local development signing alias is `bookshelf-export`, with password `local-export-only`.

## Regression checks

The PDF checks exercise cached input associations, reopening a reader, switching books, recording books read without exporting, already-loaded inputs, and ambiguous input rejection. After building the Java classes, run them with ECJ and Java.

```sh
java -jar "$ECJ_JAR" -1.8 -proc:none -nowarn \
  -bootclasspath "$ANDROID_JAR" -classpath v2/build/classes \
  -d v2/build/session-tests \
  v2/src/local/yul/bookshelfexport/PdfSessions.java v2/tests/*.java
java -cp "v2/build/session-tests:v2/build/classes:$ANDROID_JAR" \
  local.yul.bookshelfexport.PdfSessionsTest
```

Verify a local EPUB with the standard-library Python checker.

```sh
mkdir -p verification
python3 v2/verify_epub.py /path/to/book.epub
```

## Implementation

`v2/build.py` patches the locally decoded reader and packages the helper classes and native adapter. `ExportController` manages reader lifecycle events, loading waits, progress, cancellation, and MediaStore publication. `PdfSessions` associates PDF inputs with book identifiers as the reader opens and pauses. `native/export.c` finds the pinned input descriptors and reads the SDK's bounded PDF stream. `EpubExporter` discovers the local publication package, while `EpubRebuilder` collects NCX-linked resources and rebuilds the EPUB when OPF is unavailable.

`v2/native/include/jni.h` is an Android Open Source Project header under Apache License 2.0. Its copyright and license notice are preserved, and the license is included under `LICENSES/`.
