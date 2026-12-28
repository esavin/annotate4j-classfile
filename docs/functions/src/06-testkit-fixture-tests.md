# Testkit Fixture Tests Function

## Description

`testkit/src/test/java/annotate4j/classfile` holds the TestNG tests of the testkit's own
fixture layer, both in the `focused` group: `JarFixturesTest` checks that a jar built from a
`JarFixtures` description keeps what the description says and that the fixture helpers build
what they claim, and `SharedPoolFixturesTest` checks that every shared-pool fixture really
shares the constant pool entry it is named for and is a sound class file. They are the
preconditions the renaming tests of the sibling repository rest on.

## Key Features

- `JarFixturesTest.testAJarKeepsWhatItsDescriptionSays` writes a jar and reads it back with
  `ZipFile`: entry order, stored and deflated directory entries, compression method, time,
  per-entry comment, extra fields (Info-Zip Unix `0x7875` and a custom id), the raw manifest
  bytes and the archive comment.
- `JarFixturesTest.testTheHelpersBuildWhatTheySay` pins the manifest writer (CRLF lines, the
  empty line ending the main section, rejection of a malformed attribute, a line longer than
  80 characters and `Multi-Release:true`), `unixExtra`, `customExtra` (ids `0x0001` and
  `0x5455` rejected) and `zipWithOneNameTwice`.
- `JarFixturesTest.testAVersionedEntryComesFromSourcesCompiledForItsRelease` builds a
  multi-release jar from sources compiled with `--release 8` and `--release 11` and asserts
  that the versioned entry is the class file of its own sources (52.0 and 55.0, different
  access flags and methods), not a copy of the base file with its version number replaced.
- `JarFixturesTest.testFixturesAreReadFromAJarOnTheClassPath` loads a temporary jar with
  `classfile/synthetic/` entries through a parent-less `URLClassLoader` and asserts that
  `Corpus` reads them from the jar (`jar:` protocol), groups the directory into the
  `fixtures synthetic` source, keeps only `.class` entries sorted by entry name and derives
  their version from the bytes.
- `SharedPoolFixturesTest` has one test per sharing: one `Utf8` as the name of the class and
  a `String` constant, one `Utf8` as a field descriptor and a `String` constant, one
  `NameAndType` of a `Methodref` and of an `InvokeDynamic` call site, and one `String`
  constant loaded with `ldc` and taken as an argument of the bootstrap method of a record.
  Each test derives the sharing from the fixture bytes alone, and `sound(byte[])` requires
  that the fixture loads, validates with no violations and dumps byte for byte through
  `EntrySizeDumpBuilder`.

## Related Documentation

### Source Files
- testkit/src/test/java/annotate4j/classfile/JarFixturesTest.java - the jar fixture tests
- testkit/src/test/java/annotate4j/classfile/SharedPoolFixturesTest.java - the shared pool fixture tests
### Related Functions
- [Jar Fixtures](../testkit/03-jar-fixtures.md) - the `JarFixtures` class under test
- [Shared Pool Fixtures](../testkit/02-shared-pool-fixtures.md) - the `SharedPoolFixtures` class under test
- [Corpus Sources](../testkit/05-corpus-sources.md) - the `Corpus` class whose jar branch `JarFixturesTest` exercises

## Implementation Notes

Both classes carry the class-level `@Test(groups = "focused")`, and `testkit/pom.xml`
runs the TestNG classes concurrently with surefire (`parallel=classes`, `threadCount=4`), like
the main build. `JarFixturesTest` reaches the corpus classes reflectively through the
parent-less `URLClassLoader` (`annotate4j.classfile.tests.corpus.Corpus`,
`Corpus$Source`, `Corpus$CorpusFile`) so that the temporary jar's `classfile` directory is
found before the one on the test class path.
