# pdf: a tiny PDF writer

Package `cavesurvey.core.pdf`. Depends on [geometry](../geometry).

`Pdf` writes PDF 1.4 files with pages, filled and stroked paths (from `geometry`'s `Path2`), text in the 14 standard fonts with measured widths, colours and transparency. No fonts are embedded and nothing else is needed.

## Example

A complete example that compiles and runs (it is part of the tests) is in [docs/REUSE.md](../../docs/REUSE.md#pdf-write-a-pdf).

## Gotchas

- Coordinates are points (1/72 inch) from the top left, y down; the writer flips them for PDF.
- Text must be in the Latin-1 range (the standard fonts).

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:pdf:publishToMavenLocal` and depend on `cavesurvey:pdf:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
