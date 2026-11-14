# Verification

Device testing used Bookshelf 11.4.2 on an ARM64 Samsung S11 with a separately authenticated Bookshelf Export installation. The original installed APK was a personal debug build.

| Book | Export | Verified result |
| --- | --- | --- |
| General Chemistry, fourth edition | PDF | 1,131 physical pages; repeated exports matched the recovered original PDF |
| Student Solutions Manual to Accompany General Chemistry, fourth edition | PDF | 377 physical pages; repeated exports matched the recovered original PDF |
| Calculus, fourth edition | EPUB | 185 original chapter bodies; 60,550 MathML elements; 62,894 PNG files; cover image; 20 fonts |

Both PDFs passed full page-stream parsing. The final APK was exercised through its library buttons, including switching between cached PDFs. Seven PDF session regression checks passed.

The EPUB archive contains 63,106 entries and has zero missing local resource references or remaining reader-localhost references. All 185 chapter bodies matched the reader-served source bytes. EPUBCheck returned zero errors and one table-of-contents ordering warning on a packaging-equivalent reference export. The final device export had 63,105 byte-identical members, with only conversion time and property whitespace differing in the OPF.

The installed APK and laptop copies were verified before this source repository was prepared. Repository packaging adds configurable build-input paths. The installed APK was retained locally.

## Limits

The native PDF adapter is specific to the pinned ARM64 LearnKit binary. Other books, legacy content kinds, reader versions, and background export behavior have not been verified. Export requires an authenticated reader and a completed local book download. Keep the book open until export completes.
