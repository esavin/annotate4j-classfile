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
the jar writer load the real jars instead of a copy of the lookup.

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
  `mvn test -Djdk24-differential -Dtest=JdkClassFileDifferentialTest`.
- **The image of the JDK** (`ImageSweep`, the CI job `jdk-image`): the round trip over
  every class file of the running JDK — 27 000+ files — as a separate job, with
  `--ops` the instruction representation of every `Code` attribute as well.
- **The oracles of a class renaming** (`RenameOracles`,
  src/main/java/annotate4j/classfile/rename/RenameOracles.java — main code, since
  `RenameSweep classes` asks the same questions as the corpus tests;
  [Renaming](./06-renaming.md)): the corpus tests of the renaming rename every class of
  an artifact and check the jar the renaming wrote:
  - *the validator*: the violations of every file before the renaming are the baseline,
    compared per file by `(rule, severity, address, message)` with the new names written
    back to the old ones; a violation the baseline has not — on an entry the renaming
    added to the pool as much as on one the pool held — is a failure, and one that
    disappears is a difference;
  - *the stale types*: no class entry, descriptor or signature that the grammars read
    names a class by its old name (`Linker.mentions`);
  - *the references inside the jar*: a class reference that names a class of the jar by
    its old name is stale; one that names it by its new name must resolve to a class of
    the jar;
  - *the bytes*: every class file of the written jar is read again and written again,
    byte for byte;
  - *the virtual machine*: every class is loaded, verified and initialized in a loader
    over the jar with the platform as its parent — the test class path, where the
    original jars lie, never answers — and the classes that fail are compared with the
    classes that failed before the renaming, in the order of the original names; the
    oracle sees a reference when the code that makes it runs, so a reference left in a
    method body is seen by the stale-type oracle and by the program test, not here;
  - *the state of the references*: the snapshot of the linker built after the
    application is the snapshot the renaming expects (`LinkSnapshot.renamed`), compared
    as sets: the positions of a file do not move when its pool grows, but the order of
    the lists may.
- **The class renaming over the corpus** (`ClassRenameCorpusTest`): every ordinary class
  of snakeyaml, jackson-core and guava is renamed behind the package prefix `renamed/`
  with `adaptClassStrings(true)` — 235, 211 and 838 classes, 1297 physical class files
  among them 13 multi-release — and every oracle of a class renaming is asked of the jar
  the renaming wrote. The packages keep their relation to each other, so the renaming is
  never refused. The state the last oracle expects is built from the snapshot before the
  application (`RenameOracles.expectedState`): every class under the name it gets, every
  member under its new owner and its descriptor with the renamed classes written into
  it — an owner that is an array type among them. The classes the virtual machine can not
  initialize are compared in both directions, in the order of the old names. The three
  artifacts run in parallel, and the method depends on the focused tests.
- **The program of the renaming** (`RenameProgramTest`, the sources under
  `src/test/resources/rename`): a program that spells everything the class file format
  has — inheritance and a call through the superclass, an interface with a default
  method, a static nested class, an inner class of a generic outer class, a local and an
  anonymous class, generics with a generic method and a wildcard, an anonymous
  implementation, a lambda and a method reference, an annotation read at run time with
  the class literals of a class, of an array and of `void`, an enumeration, an
  exception, array constants, a class looked up by its name from a string constant, a
  string constant that shares its entry of the constant pool with the name of a class
  and, from release 17, records looked up by name — is compiled when the test runs for
  the releases 8, 11, 17 and 21. After every class of the program is renamed into
  another package, `App.run()` in a `URLClassLoader` over the written jar with the
  platform as its parent returns the string it returned before; without
  `adaptClassStrings(true)` the lookups by name fail and the shared entry keeps its
  text: the lookups by name are what the option is for.
- **The multi-release files under a loader** (`MultiReleaseRenameTest`): one
  `URLClassLoader` reads the files of its own runtime only, so the oracle of the virtual
  machine covers one version of every class. The test loads the entries of the jar for
  the runtimes 8, 9, 11, 16, 17 and 21 with a loader of its own that takes, for a runtime
  `N`, the newest file of a class not above `N` — the base file counting as the version
  0 — before and after every class is renamed: a base caller with a versioned callee, the
  file of version 9 of one class with the file of version 17 of another, and a class
  that inherits the same method from one superclass up to 16 and from another from 17.
- **The sweep of the class renaming** (`RenameSweep classes` in `RenameSweepCorpusTest`,
  [Rename Sweep](../functions/05-rename-sweep.md)): the tool renames every ordinary class
  of every one of the seven artifacts and asks the oracles of the jar it wrote; the run
  ends with `RESULT: OK`, every class of the base entries is a candidate and is
  renamed, every class file is written and read again, and the counters add up:
  candidates = renamed + diagnosed rejected.
- **The oracles are checked with mutations.** A mutation is a change of the mechanism or
  of the tool made on an export of the sources, never in the repository, and the tests
  must turn red:
  - the plan forgets one `CONSTANT_Class_info` entry — a class entry that no member
    reference, `this_class` or `super_class` uses: the stale-type oracle is red
    (`RenameOraclesTest`: no old name is read as a type), and where that class takes
    part in a selection the rehearsal is red before any oracle is asked
    (`E-SELECTION-CHANGED`, `E-AMBIGUOUS-RESOLUTION`);
  - the plan and the pool editor change an entry that a string constant shares with the
    name of a class in place: the tests of the string constants are red ("the string
    constant keeps its text"), and the program says at run time that the constant
    followed the class (`RenameProgramTest`, four releases); with the guard of the pool
    editor intact the editor refuses the change, and eleven tests are red with its
    `IllegalStateException`;
  - the plan leaves the descriptor of a member reference as it was: the rehearsal is
    red with `E-RESOLUTION-CHANGED`, and the corpus test says that the renaming is
    refused;
  - the pool editor leaves the count of the pool one behind what it adds: the reader of
    the JDK and the model still agree on every original file and no longer on the
    renamed ones — the dumper refuses the container before its first byte;
  - the tool does not ask the oracle of the state of the references: the test of that
    oracle through the hook of the tool is red.

  The pinning tests of the mechanism, green when they arrived, are seen red under
  mutations too: the undo log not played back, the virtual pool not told of a change in
  place, a row of `InnerClasses` not redirected, a validator refusing the dollar, a
  warning for every class, the name of a constant of an enumeration adapted, the names
  of the components of a record adapted, a package request covering its own classes
  only.

### The oracles of a member renaming

The corpus tests of the members and of the families
(`MemberRenameCorpusTest`, `FamilyRenameCorpusTest`) ask the same oracles of a member
renaming that the class renaming does, with two differences:

- **The state of the references is what the `Renamer` expects** (`Renamer.expectedState()`):
  the snapshot before the application with the classes, the descriptors and the names of
  the members mapped through the final names — a declaration by its family, a reference by
  the place it stands at and the view that resolved it, for the views of a physically
  renamed member take different names. A use of a member that the final state has not, or
  has where the renaming does not expect it, is `E-RESOLUTION-CHANGED` at the place.
- **The set that is applied is the set the class files alone keep.** The members that
  a stream or the launcher finds by their names — `main`, a native method, the methods of
  serialization, the implementation method of a lambda, a field of a `Serializable` class —
  are left as they are, so that the oracle of the virtual machine compares the classes it
  could not initialize before and after the renaming without the lookups the mechanism
  does not rewrite. What the mechanism refuses outright — a constructor, a constant of an
  enumeration, a member the files of its class declare differently — is refused in the
  report of the refused ones, each with the code the plan refuses it with.

The members are renamed with one name per logical member, and the families with one name
per family: the reference of another file resolves the member in the view of its own, and
the views of a multi-release jar must agree on the name.

`MemberRenameCorpusTest` and `FamilyRenameCorpusTest` both run in `mvn test` over three
artifacts. (`FamilyRenameCorpusTest` was out of the default run while the suite executed
its test classes one after another — the budget of the plan, section 5.1, did not hold
with it — and came back when the classes started to run concurrently;
`-Dtest=FamilyRenameCorpusTest` still runs it on its own.)

### The fixtures
**File:** testkit/src/main/java/annotate4j/classfile/ClassFileFixtures.java, src/test/java/annotate4j/classfile/handler/MinimalClassFile.java, testkit/src/main/java/annotate4j/classfile/tests/corpus/LoaderWarnings.java, testkit/src/main/java/annotate4j/classfile/JarFixtures.java, testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java, src/test/java/annotate4j/classfile/tests/corpus/CorpusSpaces.java, testkit/src/main/java/annotate4j/classfile/JarComparison.java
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
- `CorpusSpaces.spaceOf(Source)` and `CorpusSpaces.entryOf(CorpusFile)` bring the sources
  of the corpus that have no source root into a class space through a jar built from
  their files: the public API of the space only.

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
acceptance runs of the renaming, which read the whole corpus and load every renamed
class in a virtual machine, are a separate job that does not extend the time of a
normal build.
**Features:**
- The job `verify` runs `mvn -B verify` on JDK 21 and on JDK 25; JDK 17 is installed
  next to the matrix JDK for the 51.0 sources, and its home is given in `JDK17_HOME`.
- annotate4j-core is checked out as a sibling directory and installed into the local
  Maven repository first, because it is not published to a remote repository.
- The job `jdk-image` packages the project on JDK 25 and runs
  `java -Xss16m -cp target/classes:<core.jar> annotate4j.classfile.handler.ImageSweep --ops jrt:/`
  over the whole image of the running JDK.
- The job `rename-sweep` (plan task 7.3) is the acceptance run of the renaming plan over
  the whole corpus, on JDK 25:
  - the seven test-scoped artifacts are collected into one directory with
    `dependency:copy-dependencies` (`-DincludeScope=test -DexcludeTransitive=true`,
    TestNG and annotate4j-core excluded), so the source operand names exactly the seven
    jars — and `--expect-jars 7` makes the tool itself refuse any other number;
  - the three modes run one after another over that directory:
    `RenameSweep classes --adapt-strings <dir>`, `RenameSweep members --adapt-strings
    <dir>` and `RenameSweep families --adapt-strings <dir>`, each with `-Xss16m -Xmx4g`
    and with `--save-failures` naming a directory of the run, so the summary of a
    failing run and its written jars can be uploaded;
  - the same job runs the profile `jdk24-differential`
    (`mvn test -Djdk24-differential -Dtest=JdkClassFileDifferentialTest`), whose
    renamed-output providers rename every source of the corpus the way the three modes
    do and compare every file of every output with the reading of
    `java.lang.classfile`;
  - the step `The main code imports no java.lang.classfile` keeps the tool, which is
    built with release 21, free of the JDK 24+ API: the checks of that API belong to the
    test profile alone;
  - the job ends with a timeout and an artifact upload that keep the report and the
    jars of a failing run; the measured green run of the job fixes the limits.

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
  `parallel=classes`, as many threads as the machine has cores — and the full suite takes
  about half of its sequential time. The long runs over the whole image of the JDK
  belong to the separate CI job and to the sweep tools, not to the suite.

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
- src/main/java/annotate4j/classfile/rename/RenameOracles.java - the oracles of a class renaming: the validator, the stale types, the references inside the jar, the bytes, the virtual machine, the state of the references
- src/test/java/annotate4j/classfile/rename/RenameOraclesTest.java - TestNG test: every oracle finds nothing after a sound renaming, and sees a reference left behind
- src/test/java/annotate4j/classfile/tests/corpus/ClassRenameCorpusTest.java
- src/test/java/annotate4j/classfile/tests/corpus/MemberRenameCorpusTest.java
- src/test/java/annotate4j/classfile/tests/corpus/FamilyRenameCorpusTest.java - TestNG test over the corpus: every class of three artifacts is renamed and every oracle is green
- src/test/java/annotate4j/classfile/tests/rename/RenameProgramTest.java - TestNG test: the program of the renaming says the same after every class is renamed, for the releases 8, 11, 17 and 21
- src/test/resources/rename - the sources of the program of the renaming and of its records
- src/test/java/annotate4j/classfile/rename/MultiReleaseRenameTest.java - TestNG test: every runtime of a multi-release jar reads the same version of every class before and after the renaming
- src/test/java/annotate4j/classfile/tests/corpus/RenameSweepCorpusTest.java - TestNG test over the corpus: `RESULT: OK` of the sweep tool on every artifact

### The fixtures
- testkit/src/main/java/annotate4j/classfile/ClassFileFixtures.java - compiled sources, versions, the loader, the validator, the class file builder
- src/test/java/annotate4j/classfile/handler/MinimalClassFile.java - a minimal class with a given `code[]`
- testkit/src/main/java/annotate4j/classfile/tests/corpus/LoaderWarnings.java - silences the injection warnings of core
- testkit/src/main/java/annotate4j/classfile/JarFixtures.java - jars for the tests, entry by entry; signing; the zip with one name twice
- testkit/src/test/java/annotate4j/classfile/JarFixturesTest.java - TestNG test: what a described jar keeps, what the helpers build, the fixtures read from a jar
- testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java - four class files with one pool entry shared by two roles
- testkit/src/test/java/annotate4j/classfile/SharedPoolFixturesTest.java - TestNG test: the preconditions of the shared entries
- src/test/java/annotate4j/classfile/tests/corpus/CorpusSpaces.java - the sources of the corpus as class spaces
- src/test/java/annotate4j/classfile/tests/corpus/CorpusFixturesTest.java - TestNG test: the seven artifacts, the corpus as class spaces
- testkit/src/main/java/annotate4j/classfile/JarComparison.java - the comparison of two jars at the promised level

### The build
- pom.xml - the seven test-scoped artifacts of the corpus, the test-scoped `annotate4j-classfile-testkit` dependency and the `jdk24-differential` profile
- testkit/pom.xml - the `annotate4j-classfile-testkit` jar: the shared fixtures, the corpus and the committed `classfile` resources
- .github/workflows/build.yml - the CI jobs `verify`, `jdk-image` and `rename-sweep`

---
*Last updated: 2026-12-11*
*Areas: annotate4j-classfile*
