# Corpus Round-Trip, Validation and Resilience Function

## Description
These tests run the model over the shared class file corpus (built by `Corpus` in the
`testkit/` project) and assert three properties on every file: the bytes read back out of
the model are the bytes that went in, the validator reports no `ERROR` (and no `WARNING`)
on a correct file, and a deliberately corrupted file fails with a managed
`FieldReadException` instead of an unchecked exception. A fourth test pins the version
coverage of the corpus: every version from `48.0` to `69.0` plus `69.65535` must be
represented, or reported as skipped with the reason why the running JDK cannot produce it.

## Key Features
- **Byte-for-byte round trip** — `RoundTripTest` loads every file of a corpus source with
  `ClassFileFixtures.load`, writes it back with `EntrySizeDumpBuilder` and compares the two
  arrays; a difference is reported with the offset and both byte values
  (`describeDifference`), and one test invocation runs one corpus *source*.
- **Validator on the corpus** — `CorpusValidationTest` runs `ClassFileFixtures.validate`
  over every corpus file; an `ERROR`, a `WARNING`, or a file that fails to load is listed
  and fails the test, because the corpus is correct by construction.
- **Corruption resilience** — `CorruptionResilienceTest` takes a sample of the corpus (the
  smallest and the largest file of every version, up to `SAMPLE_SIZE_LIMIT`), truncates it
  at every position (files up to `TRUNCATE_EVERYWHERE_LIMIT`, larger ones at
  `TRUNCATION_SAMPLES` sampled positions) and applies random single-byte mutations
  (`MUTATIONS_PER_FILE`, scaled down for large files, never below `MIN_MUTATIONS`, fixed
  `SEED`). Each corruption must end in a `FieldReadException`, or in a
  `FieldWriteException` when a partially mutated but loaded model is dumped.
- **Version coverage** — `CorpusVersionsTest` is a data-provider test over the versions
  `48.0`…`69.0` and `69.65535`; `unavailable(String)` explains why the running JDK cannot
  compile a version (for example `51.0` when no JDK 17 was found, or a preview version on a
  JDK other than 25) and the missing version is then skipped rather than failed.
- **Loader warnings silenced** — the corpus loads run inside `LoaderWarnings.silence()` so
  that the expected load warnings of the negative cases do not flood the test output.

## Key Classes
| Test | Package | What it asserts |
|---|---|---|
| `RoundTripTest` | `annotate4j.classfile.tests.corpus` | every file of a source dumps back byte for byte |
| `CorpusValidationTest` | `annotate4j.classfile.tests.corpus` | no rule reports an `ERROR`/`WARNING` on the corpus |
| `CorruptionResilienceTest` | `annotate4j.classfile.tests.corpus` | corruption surfaces only as `FieldReadException` / `FieldWriteException` |
| `CorpusVersionsTest` | `annotate4j.classfile.tests.corpus` | the corpus holds a file of every version, or the version is skipped with a reason |

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - how the corpus, concurrency and the test layout fit together
### Source Files
- src/test/java/annotate4j/classfile/tests/corpus/RoundTripTest.java - byte-for-byte round trip over the corpus
- src/test/java/annotate4j/classfile/tests/corpus/CorpusValidationTest.java - validator over the corpus
- src/test/java/annotate4j/classfile/tests/corpus/CorruptionResilienceTest.java - truncation and mutation of corpus files
- src/test/java/annotate4j/classfile/tests/corpus/CorpusVersionsTest.java - version coverage of the corpus
- testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java - the corpus definition used by all of them
### Related Functions
- [Specification Coverage and Corpus Texts](./02-specification-coverage-and-texts.md) - the other corpus consumers
- [Class File Structure and Loader Regression Tests](./03-structure-and-loader-regressions.md) - focused round-trip tests on single crafted files

## Implementation Notes
The files of one source are processed with `parallelStream()`; every file gets its own
loader, and shared failure lists are filled under `synchronized`. Failures are sorted and
printed with `[corpus]` prefixes before the assertion, so a red build names the file and
offset. The suite runs test classes concurrently (`<parallel>classes</parallel>` in
`pom.xml`), which the corpus caches support by being synchronized.
