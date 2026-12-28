# Test Suite Architecture Design

## Overview
The suite is a TestNG source tree (`src/test/java/annotate4j/classfile`) that verifies the
class file model, the loaders, the dump builder, the utilities, the validator and the
command line handlers. It has no production code of its own: every helper either builds
bytes (`MinimalClassFile`, `ClassFileFixtures.ClassFileBuilder`) or walks a loaded model
independently of the code it checks (`InstructionWalker`, `ClassFileTexts`, `SpecCoverage`).
Fixtures and the committed class file corpus live in the nested `testkit/` Maven project,
which is consumed as a test-scoped dependency.

## Architecture / Components

### Test packages
**File:** `src/test/java/annotate4j/classfile/`
**Purpose:** the tests are grouped by the area they pin, one package per area:

| Package | Contents |
|---|---|
| `tests` | focused regression tests of the pool, attributes, UTF-8, instructions, dump and loader, plus `InstructionWalker` |
| `tests.corpus` | corpus-wide checks: round trip, validation, resilience, version coverage, specification coverage, descriptor and signature texts |
| `tests.docs` | the documentation guard |
| `validation` | the validator framework test and the "nothing on correct files" test |
| `validation.rule` | one test class per validation rule |
| `utils` | modified UTF-8, descriptors, signatures, and the independent instruction walker tests |
| `version` | `ClassFileVersion` and the `@Since` tables |
| `handler` | `ImageSweep`, the instruction representation check, problem reports, `MinimalClassFile` |
| `dump`, `loader` | the placeholder rule and the `attribute_length` boundary |

**API / Interface:** the independent walker used as the oracle of the instruction tests:

```java
static int fixedLength(int opcode) {
    boolean defined = opcode >= 0 && opcode <= 202 || opcode == 254 || opcode == 255;
    if (!defined || opcode == TABLESWITCH || opcode == LOOKUPSWITCH || opcode == WIDE) {
        return -1;
    }
```

### Fixtures and corpus (testkit)
**File:** `testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java`
**Purpose:** the shared corpus of class files, grouped into named *sources* — an artifact
(a test-scoped dependency read as zip bytes), a fixture directory
(`testkit/src/main/resources/classfile`), a set of sources compiled at run time, and files
synthesized byte by byte. `ClassFileFixtures`, `JarFixtures`, `SharedPoolFixtures`,
`CompiledSources`, `SynthesizedFiles` and `LoaderWarnings` live next to it.
**API / Interface:**

```java
public record CorpusFile(String origin, String path, byte[] bytes) {
```

The corpus is built once per JVM and cached; `Corpus.files()` and the `files()` of every
source are synchronized, because the test classes run concurrently.

### Test execution
**File:** `pom.xml`
**Purpose:** the surefire configuration runs the test classes concurrently; the corpus loads
are the expensive part of the suite and each file has its own loader.
**API / Interface:**

```xml
<parallel>classes</parallel>
<threadCount>4</threadCount>
```

The `jdk24-differential` profile adds `src/test/java-jdk24` as a test source and compiles
the tests with `<testRelease>24</testRelease>`, so the differential test against the
`java.lang.classfile` API of the JDK stays off the default release 21 build.

### Shared walkers
**File:** `src/test/java/annotate4j/classfile/tests/corpus/SpecCoverage.java`
**Purpose:** `SpecCoverage.over(List<CorpusFile>)` loads every corpus file, counts each
construction of the tables of chapter 4 of the specification into synchronized cells and
reports the missing ones; `ClassFileTexts` walks the descriptor and signature sites of a
loaded class file so the text checks can count the sites they reached.

### Documentation guard
**File:** `src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java`
**Purpose:** keeps the project documentation a compile-checked artifact: the document names
and links, the cited `src/...` paths, the rule table of the validator document and every
fenced `java` example are checked against the current tree and API on every build.

## Design Decisions
- **Oracles share no code with the model.** `InstructionWalker` re-implements the
  `JVMS §6.5` length table, and `ClassFileTexts` walks the model directly rather than
  through `Descriptors`/`Signatures`; a defect in the utility then cannot hide itself.
- **Spec tables are transcribed into the tests.** `SinceTablesTest` writes out tables 4.4-B
  and 4.7-B and `SpecCoverage` writes out the counted construction sets, so a new
  specification edition is adopted by updating the test rather than by trusting the model.
- **Fixtures live in a separate project.** `testkit/` compiles against `annotate4j-classfile`
  and packages the committed class file resources; keeping it out of the main reactor avoids
  a cycle (see the dependency comment in `pom.xml`).
- **Runtime compilation over checked-in binaries.** Where a test needs a specific class
  file shape, it compiles a small source with `ToolProvider.getSystemJavaCompiler()` (or
  builds the bytes by hand) and skips with `SkipException` when no compiler is available, so
  the suite has no stale binaries to maintain.
- **Negative cases silence the loader.** `LoaderWarnings.silence()` wraps the corpus and
  corruption walks, so expected load warnings do not drown the `[corpus]` diagnostics.
- **The `focused` group runs first.** `DescriptorsTest`, `ModifiedUtf8EncodeTest` and
  `SignaturesTest` carry the class-level `@Test(groups = "focused")`, and the corpus text
  test depends on that group with `ignoreMissingDependencies = true`, so a grammar defect
  surfaces in seconds instead of after a corpus walk.

## Source Files
- src/test/java/annotate4j/classfile/tests/corpus/SpecCoverage.java - the specification coverage walk
- src/test/java/annotate4j/classfile/tests/corpus/ClassFileTexts.java - the descriptor and signature site walk
- src/test/java/annotate4j/classfile/tests/InstructionWalker.java - the independent instruction walk
- src/test/java/annotate4j/classfile/handler/MinimalClassFile.java - hand-built class files for the handler tests
- src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java - the documentation guard
- testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java - the corpus definition consumed by the suite
- pom.xml - surefire concurrency and the `jdk24-differential` profile

## Related Documentation

- [test-suite Functions](../../functions/test-suite.md) - what the module does from the user's side
- [test-suite Design Index](../test-suite.md) - the design index of the module
