# Version and Specification Table Tests Function

## Description
The class file format version is a `major.minor` pair, and the model records, on each
structure that appeared after `45.3`, the version that introduced it with the `@Since`
annotation. `ClassFileVersionTest` covers the `ClassFileVersion` type that carries the pair
and answers "is this structure defined in a file of this version?".
`SinceTablesTest` pins every `@Since` in the model to the tables of the JVM specification
(table 4.4-B for the constant pool tags, table 4.7-B for the attributes, plus
`invokedynamic`), written out in the test itself.

## Key Features
- **Ordering and identity** (`ClassFileVersionTest`) — `testTheOrderIsMajorThenMinor`
  compares versions such as `45.3`, `52.0`, `58.65535`, `69.65535` as totals ordered by
  major first, with `compareTo` agreeing with `equals`; `testToString` and the accessors are
  checked against the pair.
- **Supported range** — `testThereIsAConstantPerSupportedRelease`, `testIsSupported`,
  `testIsPreview` and `testTheSupportedRangeIncludesThePreviewClassFilesOfItsReleases`
  cover the range of accepted versions and the preview class files of its releases.
- **Unsigned minor** — the model keeps `major_version` and `minor_version` as a `short`, so
  `65535` is the negative `-1` there; `testANegativeShortIsReadAsTheUnsignedValue` and
  `testAVersionOutsideTheRangeOfU2IsRejected` pin the conversion on real class file bytes
  compiled by the running JDK.
- **Structure availability** — `testAStructureIsDefinedInAFileOfItsReleaseOrLater` and
  `testAPreviewClassFileDefinesTheStructuresOfTheNextTwoReleases` state the rule: a
  structure of a later version is defined only in a file at least that new, or, for a
  preview class file, when the structure belongs to one of the next two releases.
- **Tables written out** (`SinceTablesTest`) — `CONSTANT_POOL` holds the `Tag(kind, tag,
  type, major, minor)` rows of table 4.4-B, `ATTRIBUTES` the `AttributeRow(name, type,
  major, minor)` rows of table 4.7-B, and `OperationRow(type, major, minor)` the single
  instruction row of `invokedynamic`.
- **Dispatch and annotation agreement** — the test verifies that every tag selects the class
  its row names, every attribute name selects the class of its row, every structure after
  `45.3` carries the version of the table, the structures of `45.3` carry no `@Since`, every
  entry of the dispatch tables appears in the tables, and the classes carrying a `@Since`
  are exactly the ones the tables list.
- **Annotation contract** — `@Since` is retained at run time
  (`RetentionPolicy.RUNTIME`), marks types only (`ElementType.TYPE`), and its `minor`
  element defaults to `0` so a structure of a final version is `@Since(major)`.

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - where the spec-pinned tests sit in the suite
### Source Files
- src/test/java/annotate4j/classfile/version/ClassFileVersionTest.java - ordering, range and preview rules of a version
- src/test/java/annotate4j/classfile/version/SinceTablesTest.java - the `@Since` annotations against tables 4.4-B and 4.7-B
### Related Functions
- [Validator Framework and Rule Tests](./05-validator-and-rule-tests.md) - the validator that reads `@Since` from the loaded classes
- [Version Rules](../classfile-validation/04-version-rules.md) - the rules that consume the version tables

## Implementation Notes
Both test classes address the version types by name
(`annotate4j.classfile.version.ClassFileVersion`, `annotate4j.classfile.version.Since`) and
call them reflectively, so the tests compile against a tree that does not yet declare them.
`SinceTablesTest` fails when a structure has no `@Since` although its table row gives a
version, when the version differs, when a class carries a `@Since` but no row gives it one,
and when the dispatch tables send a tag or attribute to a class that is in neither table —
changing the specification edition means updating the tables in the test.
