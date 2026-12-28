# Specification Coverage and Corpus Texts Function

## Description
Two corpus-wide checks guard the *completeness* of the test corpus itself rather than the
behavior of one API. `SpecCoverage` walks the loaded model of every corpus file and counts
each construction of the tables of chapter 4 of the JVM specification; `SpecCoverageTest`
fails when a construction never occurs and writes the coverage matrix to
`target/spec-coverage.md`. `ClassFileTexts` walks every descriptor and signature site of a
loaded class file, and `TextsCorpusTest` requires each of those texts to be read by the
grammar and rewritten back to the very same text.

## Key Features
- **Counted constructions** (`SpecCoverage`) — the 17 constant pool tags of table 4.4-B
  (`CONSTANT_POOL_TAGS`), the 30 predefined attributes of table 4.7-B each in every location
  of table 4.7-C (`ATTRIBUTE_LOCATIONS`, as `"name @ location"` pairs), the 7 stack map
  frame kinds (`FRAME_KINDS`), the 9 verification type tags (`VERIFICATION_TYPES`), the 22
  `target_type` values of table 4.7.20-A (`TARGET_TYPES`) and the 13 `element_value` tags of
  section 4.7.16.1 (`ELEMENT_VALUE_TAGS`).
- **Report** — `SpecCoverage.missing()` returns the constructions the corpus lacks;
  `SpecCoverage.matrix()` renders the markdown tables, each row carrying the count and the
  first corpus file the construction was seen in.
- **Text sites** (`ClassFileTexts`) — the descriptor sites are the `DescriptorSite` values
  `FIELD`, `METHOD`, `RECORD_COMPONENT`, `NAME_AND_TYPE`, `METHOD_TYPE`, `LOCAL_VARIABLE`,
  `ANNOTATION_TYPE`, `TYPE_ANNOTATION`, `ENUM_TYPE` and `CLASS_LITERAL`; the signature sites
  are the `SignatureSite` values covering every `Signature` attribute and the
  `signature_index` of a `LocalVariableTypeTable` row.
- **Identity rewrite** — `TextsCorpusTest` renames every text with the identity operator
  and requires the same text back, then renames for real with the prefix `RENAMED`
  (`"renamed/"`) and requires the prefixed names to be read again; a signature in the
  suffix form of a nested class is allowed to lose the outer type arguments
  (`OUTER_ARGUMENTS_END` is `">."`).
- **Focused-first ordering** — the corpus text test depends on the TestNG group `focused`
  (`dependsOnGroups = "focused"`, `ignoreMissingDependencies = true`), so a defect shows in
  the focused utility tests before the slow corpus walk.

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - corpus sources and the shared walkers
### Source Files
- src/test/java/annotate4j/classfile/tests/corpus/SpecCoverage.java - the coverage walk and its matrix
- src/test/java/annotate4j/classfile/tests/corpus/SpecCoverageTest.java - asserts the coverage is full
- src/test/java/annotate4j/classfile/tests/corpus/ClassFileTexts.java - the descriptor and signature site walk
- src/test/java/annotate4j/classfile/tests/corpus/TextsCorpusTest.java - identity and real renames of every text
### Related Functions
- [Corpus Round-Trip, Validation and Resilience Tests](./01-corpus-round-trip-and-resilience.md) - the other consumers of the corpus
- [Utility Tests](./06-utility-tests.md) - the focused tests of `Descriptors` and `Signatures` this walk guards
- [Descriptors and Signatures](../classfile-utils/02-descriptors-and-signatures.md) - the utilities under test

## Implementation Notes
`SpecCoverage.over(List<CorpusFile>)` loads the files in parallel and collects into
`ConcurrentHashMap` cells; `Cell.add` is synchronized and keeps the first file as the
example. `ClassFileTexts` walks the model directly instead of going through the utilities,
so the check is independent of the code it verifies. `SpecCoverageTest` writes its matrix
with `Files.writeString` to `target/spec-coverage.md` before asserting.
