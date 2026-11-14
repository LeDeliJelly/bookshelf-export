# What I checked

I tested the separate Bookshelf Export app on my ARM64 Samsung S11, signed into Bookshelf 11.4.2. These are the three books I used.

| Book | Format | Result |
| --- | --- | --- |
| General Chemistry, fourth edition | PDF | 1,131 pages. Repeated exports matched the recovered original PDF. |
| Student Solutions Manual to Accompany General Chemistry, fourth edition | PDF | 377 pages. Repeated exports matched the recovered original PDF. |
| Calculus, fourth edition | EPUB | 185 chapter bodies, 60,550 MathML expressions, 62,894 PNGs, the cover image, and 20 fonts. |

Both PDFs passed full page-stream parsing. I also tested the download buttons in the library and switched between cached PDFs to check that the app picked the right book. All seven PDF session checks passed.

For Calculus, the EPUB has 63,106 entries. The resource check found zero missing local files and zero remaining reader-localhost references. All 185 chapter bodies matched the bytes served by the reader.

EPUBCheck returned zero errors and one table-of-contents ordering warning on the reference export. I compared the final device export against that checked copy. It had 63,105 byte-identical files. The OPF was equivalent apart from the conversion time and whitespace in its properties.

The installed APK and exported books were checked before I prepared this repo. The repo's build script adds configurable paths for the local build inputs.

## Things to keep in mind

This is a personal debug build tied to the pinned ARM64 LearnKit binary. Other books, legacy formats, reader versions, and background exports still need testing. Sign into the reader, finish downloading the book, and keep it open until the export finishes.
