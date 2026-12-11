# Test Corpus Design

## Overview

The tests of the project are proven on a corpus of real class files of every version the
model supports: 2600+ files of the versions 48.0 through 69.0 and of the preview class
files of these releases (minor version 65535). The corpus is shared — built once per JVM
when the first test asks for it — and every oracle over it is a test that walks the same
files: the byte-exact round trip, the coverage of the versions, the coverage of the
constructions of chapter 4 of the JVM specification, the validator, the resilience to
corruption, and the differential test against the class file API of the JDK. The small
files a test needs in a shape no compiler writes — a record with a wrong
`attribute_length`, a constant pool with one shared entry, a jar with directory entries —
are made by the fixtures at run time.

## Architecture / Components

### The corpus
**File:** testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java
**Purpose:** every class file the tests share, grouped into named sources. A source is
one origin of files; the corpus is built once per JVM and cached — the compilation of the
sources takes a few seconds and every test class of the package uses the same files.
**Features:** four kinds of sources:
- **Artifacts** — seven test-scoped dependencies of `pom.xml`, read as a zip of bytes;
  their classes are never loaded. They are the real files: every Java 5 feature
  (`guava r07`), annotation types with `AnnotationDefault` (`jsr305 3.0.2`),
  `StackMapTable` (`commons-lang3 3.4`), `SourceDebugExtension`, all seven stack map
  frame kinds and a `CONSTANT_Utf8_info` of 61 116 bytes (`kotlin-stdlib 1.0.7`),
  the `$assertionsDisabled` idiom of 48.0 (`lucene-core 2.9.4`), and the two multi-release
  jars: `jackson-core 2.18.3` (a 52.0 root and versioned entries for 9, 11, 17, 21 and
  22) and `snakeyaml 2.3` (a 51.0 root and versioned entries for 9).

  **The seven versions are pinned and must not be upgraded** — neither by hand nor by an
  automated dependency-update PR (Dependabot / Renovate). Changing a version changes the
  corpus the oracles measure: a newer `lucene-core`, `guava`, `jsr305` or `commons-lang3`
  drops the 48.0/49.0/50.0 files, another `kotlin-stdlib` loses the 61 116-byte
  `CONSTANT_Utf8_info`, and another `jackson-core` or `snakeyaml` changes the multi-release
  entries. Every jar is opened as a zip and its classes are never loaded into the JVM, so
  known vulnerabilities in these old versions are not exploitable by the tests; the same
  seven coordinates are listed under `ignore` in `.github/dependabot.yml` (for `/` and
  `/testkit`), and any security alert for them is dismissed as test-only fixture data.
- **Fixtures** — the committed directories of `testkit/src/main/resources/classfile`,
  packaged in the `annotate4j-classfile-testkit` jar and read from the jar (`jar:`) or
  from `target/classes` (`file:`): the 48.0
  files compiled by javac 1.8.0 with `strictfp` and `assert`, and the preview class
  files of the JDK 14/15/16/17/21 compilers, each directory with its sources and an
  `ORIGIN.md`.
- **Compiled sources** — compiled when the corpus is first used, with the system Java
  compiler for every release it accepts (`--release 8` ... `--release 25`), with the
  `javac` of a JDK 17 for `--release 7` (51.0), and with `--enable-preview` for
  69.65535 on JDK 25 (`CompiledSources`).
- **Synthesized files** — structures no compiler writes into a plain class, built byte by
  byte (`SynthesizedFiles`): a `CONSTANT_Dynamic_info` loaded with `ldc` and a
  `module-info` with the `ModulePackages` and `ModuleMainClass` attributes the `jar`
  tool adds.

**API / Interface:**
```java
public record CorpusFile(String origin, String path, byte[] bytes)
public interface Source {
    public String name();

    public List<CorpusFile> files() throws IOException;
}
public static List<Source> sources()
public static synchronized List<CorpusFile> files() throws IOException
public static Map<String, Path> artifacts() throws IOException
public static int release()
public static Optional<Path> jdk17Home()
```

The corpus and the shared fixtures live in the nested `testkit/` project and are packaged
in the `annotate4j:annotate4j-classfile-testkit:1.0` jar: `Corpus` (with `CorpusFile` and
`Source`) and the fixture classes are `public` so the tests of both the model and the
manipulator reach them through a test-scoped dependency, without copying them.
`artifacts()` gives the seven artifacts by name with the path of their jar — a class file
inside a jar identifies it on the class path — so that the tests of the class space and
the jar writer in `annotate4j-classfile-manipulator` load the real jars instead of a copy
of the lookup.

**The corpus tests depend on the focused tests.** A test over an artifact loads hundreds
of class files and takes half a minute; a focused test shows the same defect in seconds.
Every test method over the corpus declares
`@Test(dependsOnGroups = "focused", ignoreMissingDependencies = true)`: it runs after the
focused tests, it is skipped when one of them failed, and it runs alone when the class is
run alone. The annotation is on the methods, not on the class — TestNG 7.9 honours
`ignoreMissingDependencies` on a method only. A dependency on one test of another class
by its name (`dependsOnMethods`) would refuse to run the class alone — TestNG reports a
method the run does not include — so the corpus tests depend on the group and never on a
single method.

### The oracles
**File:** src/test/java/annotate4j/classfile/tests/corpus/RoundTripTest.java, src/test/java/annotate4j/classfile/tests/corpus/CorpusVersionsTest.java, src/test/java/annotate4j/classfile/tests/corpus/SpecCoverageTest.java, src/test/java/annotate4j/classfile/tests/corpus/CorpusValidationTest.java, src/test/java/annotate4j/classfile/tests/corpus/CorruptionResilienceTest.java, src/test/java-jdk24/annotate4j/classfile/tests/corpus/JdkClassFileDifferentialTest.java
**Purpose:** independent checks of the model over the corpus, each failing on the first
file that disagrees. None of them trusts a number the model computes for itself without
an independent source: the bytes of the file, the tables of the specification or the
reader of the JDK.
**Features:**
- **The byte-exact round trip** (`RoundTripTest`): every file is read with
  `EntrySizeSupportLoader`, written back with `EntrySizeDumpBuilder` — the pair of
  [Class File Loading and Dumping](../functions/01-class-file-loading-and-dumping.md) —
  and compared byte for byte; one test invocation runs one source and reports every offending file with
  the offset and both values of the first difference.
- **The coverage of the versions** (`CorpusVersionsTest`): at least one file of every
  version from 48.0 to 69.0 and of 69.65535. A version the running JDK cannot compile —
  66.0 and newer on JDK 21, 51.0 where no JDK 17 is installed — is reported as skipped
  with the reason, never silently missing and never a failure.
- **The coverage of the specification** (`SpecCoverageTest` with `SpecCoverage`): every
  construction of the tables of chapter 4 occurs in the corpus — the 17 constant pool
  tags (table 4.4-B), the 30 predefined attributes in every location table 4.7-C allows
  them, the 7 stack map frame kinds and the 9 verification type tags (table 4.7.4), the
  22 `target_type` values of type annotations (table 4.7.20-A) and the 13
  `element_value` tags. The matrix, with the count and the first file of every
  construction, is written to `target/spec-coverage.md` on every test run.
- **The validator** (`CorpusValidationTest`, the rules of
  [Validator](../functions/03-validator.md)): no rule reports an error on any file, and
  a warning on a correct file is a bug of the rule — the expected number of warnings is
  zero.
- **The resilience to corruption** (`CorruptionResilienceTest`): on a sample of the
  corpus — the smallest and the largest file of every version, up to 8 KB — the file
  truncated at every position and a few thousand random single-byte mutations must end
  in a managed `FieldReadException` (or a `FieldWriteException` on the dump), never in
  another exception or an `Error` — the lenient loader of
  [One Model for Every Version](./01-one-model-for-every-version.md).
- **The reader of the JDK** (`JdkClassFileDifferentialTest`, the optional profile
  `jdk24-differential`): every file is read by the model and by `java.lang.classfile`
  and the constant pool, the attribute names, the code lengths and the instruction
  boundaries are compared — errors a byte-exact round trip cannot see, like a wrong
  split of fields of the same total width. The test uses an API newer than the release
  level of the project, so it lives in `src/test/java-jdk24` and compiles only in its
  profile, on a JDK 24 or newer:
  `mvn test -Djdk24-differential -Dtest=JdkClassFileDifferentialTest`. The comparison of
  the renamed outputs of the corpus (the three modes `classes`, `members` and `families`)
  lives in the sibling `annotate4j-classfile-manipulator` repository.
- **The image of the JDK** (`ImageSweep`, the CI job `jdk-image`): the round trip over
  every class file of the running JDK — 27 000+ files — as a separate job, with
  `--ops` the instruction representation of every `Code` attribute as well.

The oracles of the class, member and family renaming (`RenameOracles`,
`ClassRenameCorpusTest`, `MemberRenameCorpusTest`, `FamilyRenameCorpusTest`,
`RenameProgramTest`, `MultiReleaseRenameTest`, `RenameSweepCorpusTest` and the mutation
checks of the renaming mechanism) live in the sibling `annotate4j-classfile-manipulator`
repository, which uses the same `annotate4j-classfile-testkit` corpus.

### The fixtures
**File:** testkit/src/main/java/annotate4j/classfile/ClassFileFixtures.java, src/test/java/annotate4j/classfile/handler/MinimalClassFile.java, testkit/src/main/java/annotate4j/classfile/tests/corpus/LoaderWarnings.java, testkit/src/main/java/annotate4j/classfile/JarFixtures.java, testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java, testkit/src/main/java/annotate4j/classfile/JarComparison.java
**Purpose:** class files and jars for the tests, in the shape a test needs. The model
reads any version, so a copy of a correct file whose bytes 4–7 are replaced is loaded
like any other file — "a file of another version".
**Features:**
- `ClassFileFixtures.compileDirectory(Map<String, String> sources, String... options)`
  compiles sources at run time into a directory; `compile(String name, String source,
  String... options)` returns the bytes of one class file; `compilePreview(String name)`
  a preview class file of the running JDK.
- `withVersion(byte[] classFile, int major, int minor)` returns a copy with its version
  replaced; `load(byte[])` reads it with the loader of the project; `validate(byte[])`
  and `validate(ClassFile)` run every rule; `ofRule(List<Violation>, String ruleId)`
  picks the violations of one rule.
- The readers of the raw bytes a test needs to find a place to mutate: `u2(byte[]
  classFile, int offset)`, `withU2(byte[] classFile, int offset, int value)` and
  `afterConstantPool(byte[] classFile)`.
- `ClassFileFixtures.ClassFileBuilder` builds a class file entry by entry — the constant
  pool, fields and methods with their attributes, the attributes of the class — for
  structures no compiler writes into a plain class; `ClassFileFixtures.minimalClassFile(int
  major, int minor)` is a class file without any constant, member or attribute.
- `MinimalClassFile.withCode(byte[] code)` is a class `Test` of version 52.0 with one
  static method whose `code[]` is given.
- `LoaderWarnings.silence()` silences the injection warnings of core for the duration of
  a block: a corpus test loads thousands of files, and core logs one WARNING per file
  for the structures that legitimately have no `setConstantPoolList`.
- `JarFixtures` builds a jar from a description, entry by entry: the order, directory
  entries (stored or deflated), the compression method, the time, the comment, the extra
  field, a raw manifest, an archive comment. `classFiles(Path)` makes the class files of
  a compiled directory the entries of a jar; `versionedClassFiles(Path, int)` puts them
  under `META-INF/versions/N/` — the files of a multi-release layout are compiled from
  the sources of their own release, never copied with their version replaced.
  `zipWithOneNameTwice` builds by hand what `ZipOutputStream` refuses to write; `sign`
  signs a jar with `keytool` and `jarsigner` from the {@code bin} of the running JDK, and
  `verification` is what `jarsigner -verify` says about a jar.
- `JarComparison.differences(Path, Path)` compares two jars at the level the jar writer
  promises — names and their order, content, time to the second, comment, directories —
  with `ZipFile` alone.

**API / Interface:**
```java
public static Path compileDirectory(Map<String, String> sources, String... options) throws IOException
public static byte[] compile(String name, String source, String... options) throws IOException
public static byte[] withVersion(byte[] classFile, int major, int minor)
public static ClassFile load(byte[] classFile) throws FieldReadException
public static List<Violation> validate(ClassFile classFile)
public static int afterConstantPool(byte[] classFile)
```
```java
public static JarFixtures.Jar jar()
public static JarFixtures.Entry file(String path, byte[] content)
public static JarFixtures.Entry directory(String path)
public static List<JarFixtures.Entry> classFiles(Path classes) throws IOException
public static List<JarFixtures.Entry> versionedClassFiles(Path classes, int version) throws IOException
```

### The class files with a shared pool entry
**File:** testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java
**Purpose:** the tests of the renaming mechanism need a class file in which one entry of
the constant pool serves two roles — such an entry must be copied, not edited in place —
and in the three artifacts the `mvn test` suite loads no class name and no descriptor is
shared with a string: `javac` shares an entry only when two constants are the same bytes.
Four fixtures make the two roles coincide:
- `classNameAndString()` — the `CONSTANT_Utf8_info` behind `this_class` is the value of
  the string constant `NAME` of the class;
- `descriptorAndString()` — a field descriptor is the value of a string constant;
- `nameAndTypeOfMemberAndCallSite()` — one `CONSTANT_NameAndType_info` is named by a
  `CONSTANT_Methodref_info` and by a `CONSTANT_InvokeDynamic_info`;
- `stringOfLdcAndBootstrapArgument()` — one `CONSTANT_String_info` is loaded with `ldc`
  and is an argument of the bootstrap method of a record.

Each is compiled from sources that make the roles coincide; the builder puts the index
right with a setter when `javac` did not share the entry after all, and dumps the file.
**`SharedPoolFixturesTest` is the precondition**: it derives the sharing from the bytes of
the fixture with nothing of the builder, and checks that the fixture is a sound class
file. The tests of tasks 3.2, 5.2, 5.6, 6.2 and 6.4 rest on these preconditions and cannot
pass on two different entries.

### Continuous integration
**File:** .github/workflows/build.yml
**Purpose:** the corpus depends on the JDK it runs on — the image of JDK 21 yields class
files of 65.0, the image of JDK 25 of 69.0, and only JDK 25 compiles `--release 22`
through `25` and the preview version — so the workflow runs the tests on both, and the
round trip over the whole JDK image is a separate job that does not extend the time of
a normal build. The acceptance runs of the renaming (`rename-sweep`) live in the
workflow of the sibling `annotate4j-classfile-manipulator` repository.
**Features:**
- The job `verify` runs on the JDK 21 and JDK 25 matrix; JDK 17 is installed next to the
  matrix JDK for the 51.0 sources, and its home is given in `JDK17_HOME`. Neither
  `annotate4j-core` nor `annotate4j-classfile-testkit` is published to a remote Maven
  repository, so the job bootstraps the local repository in order:
  1. checks out `annotate4j-core` as a sibling directory and runs `mvn -B install` there;
  2. installs the model jar without compiling its tests (`mvn -B compile jar:jar install:install`),
     because `testkit` compiles against the model jar while the model's `test-compile`
     needs `testkit` in the local repository;
  3. installs the nested `testkit/` project (`mvn -f testkit/pom.xml -B install`);
  4. runs the full model suite (`mvn -B verify`).
- The job `jdk-image` runs on JDK 25 with the same bootstrap (`annotate4j-core`
  `install` → model `compile jar:jar install:install` → `testkit` `install`), then
  `mvn -B -DskipTests package` (which still compiles the tests, hence the installed
  `testkit`) and runs
  `java -Xss16m -cp target/classes:<core.jar> annotate4j.classfile.handler.ImageSweep --ops jrt:/`
  over the whole image of the running JDK.
- The job `rename-sweep` — the acceptance run of the renaming over the seven corpus
  artifacts and the differential reading of the renamed outputs under
  `jdk24-differential` — lives in `.github/workflows/build.yml` of the sibling
  `annotate4j-classfile-manipulator` repository.

## Design Decisions

- **Real files first.** The artifacts are what the model must handle outside the tests:
  every idiom of every compiler and every version. A structure is added to the fixtures
  only when no artifact shows it — the preview files, the 48.0 files, the two
  synthesized class files.
- **Every oracle has an independent source of truth.** The round trip compares with the
  bytes of the file, the coverage tests with the tables of the specification, the
  differential test with the reader of the JDK, the walker with the length table of
  section 6.5. A green oracle that could not see an error is worth nothing; a new oracle
  is checked with a mutation that must turn it red.
- **A skipped version is reported, never silent.** The corpus follows the JDK it runs
  on; what that JDK cannot compile is skipped with the reason, and on JDK 25 every
  version of the range must be present.
- **One corpus per JVM, built on first use.** The compilation of the sources and the
  reading of the artifacts are expensive; they happen once and every test shares the
  result. The lazy build is synchronized: the test classes of the suite run concurrently
  (surefire `parallel=classes`), and several of them ask for the corpus at the same
  moment. The loads of the corpus tests run in parallel streams because the walks over
  thousands of files are the heavy part of the suite.
- **The suite stays within its time budget.** The test classes run concurrently — surefire
  `parallel=classes` with 4 threads (`threadCount=4` in `pom.xml`) — and the full suite
  takes about half of its sequential time. The long runs over the whole image of the JDK
  belong to the separate CI job `jdk-image` and to the sweep tools, not to the suite.

## Source Files

### The corpus
- testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java - the named sources of the corpus, built once per JVM
- testkit/src/main/java/annotate4j/classfile/tests/corpus/CompiledSources.java - the sources compiled when the corpus is first used
- testkit/src/main/java/annotate4j/classfile/tests/corpus/SynthesizedFiles.java - the two files no compiler writes
- testkit/src/main/resources/classfile/48.0/ORIGIN.md - where the 48.0 fixtures come from
- testkit/src/main/resources/classfile - the committed fixtures, each directory with its sources and an `ORIGIN.md`, packaged in the `annotate4j-classfile-testkit` jar

### The oracles
- src/test/java/annotate4j/classfile/tests/corpus/RoundTripTest.java - the byte-exact round trip
- src/test/java/annotate4j/classfile/tests/corpus/CorpusVersionsTest.java - the coverage of the versions
- src/test/java/annotate4j/classfile/tests/corpus/SpecCoverageTest.java - the coverage of the constructions of chapter 4
- src/test/java/annotate4j/classfile/tests/corpus/SpecCoverage.java - the walk that counts the constructions
- src/test/java/annotate4j/classfile/tests/corpus/CorpusValidationTest.java - the validator over the corpus
- src/test/java/annotate4j/classfile/tests/corpus/CorruptionResilienceTest.java - the resilience to corruption
- src/test/java-jdk24/annotate4j/classfile/tests/corpus/JdkClassFileDifferentialTest.java - the differential test against `java.lang.classfile`
- src/main/java/annotate4j/classfile/handler/ImageSweep.java - the sweep over the image of the JDK

The oracles of the class, member and family renaming (`RenameOracles`, `RenameOraclesTest`,
`ClassRenameCorpusTest`, `MemberRenameCorpusTest`, `FamilyRenameCorpusTest`,
`RenameProgramTest` with its `rename` test resources, `MultiReleaseRenameTest` and
`RenameSweepCorpusTest`) live in the sibling `annotate4j-classfile-manipulator` repository.

### The fixtures
- testkit/src/main/java/annotate4j/classfile/ClassFileFixtures.java - compiled sources, versions, the loader, the validator, the class file builder
- src/test/java/annotate4j/classfile/handler/MinimalClassFile.java - a minimal class with a given `code[]`
- testkit/src/main/java/annotate4j/classfile/tests/corpus/LoaderWarnings.java - silences the injection warnings of core
- testkit/src/main/java/annotate4j/classfile/JarFixtures.java - jars for the tests, entry by entry; signing; the zip with one name twice
- testkit/src/test/java/annotate4j/classfile/JarFixturesTest.java - TestNG test: what a described jar keeps, what the helpers build, the fixtures read from a jar
- testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java - four class files with one pool entry shared by two roles
- testkit/src/test/java/annotate4j/classfile/SharedPoolFixturesTest.java - TestNG test: the preconditions of the shared entries
- testkit/src/main/java/annotate4j/classfile/JarComparison.java - the comparison of two jars at the promised level

### The build
- pom.xml - the seven test-scoped artifacts of the corpus, the test-scoped `annotate4j-classfile-testkit` dependency, surefire `parallel=classes` / `threadCount=4` and the `jdk24-differential` profile
- testkit/pom.xml - the `annotate4j-classfile-testkit` jar: the shared fixtures, the corpus and the committed `classfile` resources
- .github/workflows/build.yml - the CI jobs `verify` and `jdk-image`

---
*Last updated: 2026-12-11*
*Areas: annotate4j-classfile*
