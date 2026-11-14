# Bookshelf Export

I had my textbooks downloaded in Bookshelf on my tablet and wanted to have them on my laptop too. This is a separate version of the app with a second download button that saves each book in its original format, either PDF or EPUB.

Open **My Library** and tap **Download PDF** or **Download EPUB**. There's also a download button inside the reader. Keep the book open while it exports. The file ends up in **Downloads / Bookshelf Export**.

The repo has the export code, build script, and checks. Local build inputs and generated files are covered by `.gitignore`.

## What I've tested

I tested this on my Samsung S11 with Bookshelf **11.4.2**, version code **34437**. General Chemistry and its student solutions manual export as PDFs. Calculus exports as EPUB, keeping its MathML, images, and fonts.

For Calculus, the reader didn't expose the original OPF, so the app rebuilds the EPUB package from the NCX and linked files. The chapter bodies match the original bytes. There's one table-of-contents ordering warning. More detail is in [VERIFICATION.md](VERIFICATION.md).

This is still a personal debug build. It needs Android 10 or later on ARM64. The app package is `local.yul.bookshelfexport`, and the native PDF code expects this exact LearnKit binary.

```text
42e88d304823c743115374463e0a4cdd8965c4adba037a458e0307452cb748ff
```

The supported book kinds are `pdfbook` and `epubbook`. Other kinds get an unsupported-format message. Other books and reader versions still need testing.

## Building it

Start with a local copy of Bookshelf 11.4.2 and its ARM64 split. Merge the splits with APKEditor 1.4.9 if needed, then decode the merged APK with apktool 3.0.3.

```sh
java -jar tools/apktool_3.0.3.jar d bookshelf-merged.apk -o app-v2
```

The decoded folder needs the original resources, ARM64 libraries, and `smali_classes2/com/vitalsource/` classes. The build script adds the export buttons and reader hooks, changes the package name, and handles the sign-in callback for the separate app.

You'll need Java, clang with AArch64 support, lld, zip, ECJ, Android API 36's `android.jar`, and Android build tools with `aapt2`, `d8`, `zipalign`, and `lib/apksigner.jar`.

The native helper also links against ARM64 Android copies of `libc.so` and `libdl.so`. I used the tablet's runtime libraries. Put them in `tools/android-libs/`, or set `ANDROID_NATIVE_LIBS` to their folder.

These variables let you point the build at your local files.

| Variable | What it points to |
| --- | --- |
| `BOOKSHELF_DECODED_APP` | Decoded app folder, default `app-v2/` |
| `ANDROID_BUILD_TOOLS` | Android build-tools folder |
| `ANDROID_JAR` | API 36 `android.jar` |
| `ECJ_JAR` | Eclipse compiler JAR |
| `APKTOOL_JAR` | apktool JAR, default `tools/apktool_3.0.3.jar` |
| `ANDROID_NATIVE_LIBS` | ARM64 Android libc/libdl folder |
| `BOOKSHELF_SIGNING_KEY` | Signing keystore, default `v2/development.keystore` |

The script has fallback SDK paths from my laptop. Set `ANDROID_BUILD_TOOLS`, `ANDROID_JAR`, and `ECJ_JAR` explicitly if you're building somewhere else.

```sh
python3 v2/build.py
```

The APK is written to `dist/bookshelf-export.apk`. Keep the original signing keystore locally if you want to install updates over the existing app. A new key gives it a different signing identity. The development signing alias is `bookshelf-export` and the password is `local-export-only`.

## Running the checks

There are seven PDF session checks for things like switching books, reopening the reader, and dealing with cached PDFs. After building the Java classes, run them with ECJ and Java.

```sh
java -jar "$ECJ_JAR" -1.8 -proc:none -nowarn \
  -bootclasspath "$ANDROID_JAR" -classpath v2/build/classes \
  -d v2/build/session-tests \
  v2/src/local/yul/bookshelfexport/PdfSessions.java v2/tests/*.java
java -cp "v2/build/session-tests:v2/build/classes:$ANDROID_JAR" \
  local.yul.bookshelfexport.PdfSessionsTest
```

To check an exported EPUB locally, run the Python script.

```sh
mkdir -p verification
python3 v2/verify_epub.py /path/to/book.epub
```

## Where the code is

- `v2/build.py` patches the decoded reader and builds the APK.
- `ExportController` handles the buttons, loading waits, progress, cancellation, and saving to Downloads.
- `PdfSessions` tracks which PDF input belongs to which book as the reader opens and pauses.
- `native/export.c` reads the PDF through the pinned SDK stream adapter.
- `EpubExporter` looks for the local EPUB package. `EpubRebuilder` collects the NCX-linked files and rebuilds the package when the OPF is unavailable.

The JNI header at `v2/native/include/jni.h` comes from the Android Open Source Project. Its Apache 2.0 notice is preserved, and the license is in `LICENSES/`.
