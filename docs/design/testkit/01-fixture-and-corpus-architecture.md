# Fixture and Corpus Architecture Design

## Overview

The `testkit` module is the test-scoped support library of the project, packaged as the
`annotate4j-classfile-testkit` jar (`testkit/pom.xml`). It has two layers: a fixture layer
in package `annotate4j.classfile` that produces and inspects class files and jars from the
test code, and a corpus layer in package `annotate4j.classfile.tests.corpus` that collects
the class files the corpus tests share. The fixture layer depends on the project itself
(the loader, the model, the dump builder, the validator); the corpus layer depends on the
fixture layer.

## Architecture / Components

### ClassFileFixtures — class files on demand

**File:** testkit/src/main/java/annotate4j/classfile/ClassFileFixtures.java
**Purpose:** compiles sources, edits bytes, loads and validates files, and builds files
byte by byte.
**API / Interface:**

```java
public static Path compileDirectory(Map<String, String> sources, String... options) throws IOException
public static ClassFile load(byte[] classFile) throws FieldReadException
public static List<Violation> validate(byte[] classFile) throws FieldReadException
public static byte[] withVersion(byte[] classFile, int major, int minor)
```

The nested `ClassFileBuilder` is the escape hatch for structures no compiler writes: pool
entries one by one, fields, methods, class attributes and a `Code` attribute, written by
`build(int major, int minor)`.

### SharedPoolFixtures — one pool entry, two roles

**File:** testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java
**Purpose:** produces files whose constant pool entry is shared by two roles, so a
renaming mechanism that edits in place corrupts the other role.
**API / Interface:**

```java
private static byte[] compiled(String topClass, String source, Sharing sharing, String... options) throws IOException
```

Every fixture follows the same pipeline: compile, load with `ClassFileFixtures.load`, let
a sharing lambda put the index right through the model's setters, then dump the model with
`EntrySizeDumpBuilder`. The bytes a test sees are therefore what the model writes back.

### JarFixtures and JarComparison — jars as described data

**File:** testkit/src/main/java/annotate4j/classfile/JarFixtures.java
**Purpose:** builds jars entry by entry and signs them with the tools of the running JDK.
**API / Interface:**

```java
public static Entry file(String path, byte[] content)
public static Jar jar()
public Path write(Path file) throws IOException
```

**File:** testkit/src/main/java/annotate4j/classfile/JarComparison.java
**Purpose:** compares two jars without using the writer.
**API / Interface:**

```java
public static List<String> differences(Path expected, Path actual) throws IOException
```

The two classes are deliberately independent: the fixtures build jars with
`ZipOutputStream` (and, for a zip that names one path twice, by writing the zip records by
hand), while the comparison reads both files with `ZipFile`. Neither side reuses the code
of the jar writer, so the comparison is an oracle for the writer's promises.

### Corpus — named sources of class files

**File:** testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java
**Purpose:** groups the corpus files into named sources and builds them once per JVM.
**API / Interface:**

```java
public record CorpusFile(String origin, String path, byte[] bytes)
public interface Source { public String name(); public List<CorpusFile> files() throws IOException; }
public static synchronized List<CorpusFile> files() throws IOException
```

Four source families are registered in a fixed order: the seven pinned test-scoped
artifacts (`ArtifactSource`), the committed fixture directories under `classfile`
(`FixtureSource`), the sources compiled at run time (`CompiledSources`) and the
byte-written files (`SynthesizedFiles`).

### CompiledSources and SynthesizedFiles — the generated tail of the corpus

**File:** testkit/src/main/java/annotate4j/classfile/tests/corpus/CompiledSources.java
**Purpose:** one compiled source per accepted release plus the coverage sources.
**API / Interface:**

```java
static List<Source> compiledSources()
```

**File:** testkit/src/main/java/annotate4j/classfile/tests/corpus/SynthesizedFiles.java
**Purpose:** the two class files no compiler writes.
**API / Interface:**

```java
public List<CorpusFile> files() throws IOException
```

### LoaderWarnings — the single silencer

**File:** testkit/src/main/java/annotate4j/classfile/tests/corpus/LoaderWarnings.java
**Purpose:** silences the loader's injection warnings for the duration of a block.
**API / Interface:**

```java
public static LoaderWarnings silence()
```

## Design Decisions

- **Compile, do not commit, class files of the current releases.** Only the fixtures the
  running compiler cannot reproduce (the 48.0 files, the preview versions) are committed
  under the resources of the module; everything else is compiled at run time, so the
  corpus matches the JDK that runs the tests.
- **One cache per source, one build per JVM.** `Corpus.files()` is `synchronized` and
  each `Source` caches its own file list, so a compilation or a zip read happens at most
  once even when test classes run in parallel; a source never asks `Corpus` back, so the
  lock order cannot cycle.
- **Artifacts are data, not code.** The corpus locates an artifact jar through a marker
  class on the class path and reads its entries as bytes; no class from a jar is loaded.
- **Deterministic jars.** Every entry has a time — `DEFAULT_TIME` when none is given —
  because a zip stores the time and the extended timestamp the JDK writes from it, so two
  jars built from one description must be equal.
- **Independent verification.** `JarComparison` reads with `ZipFile` and compares only
  what the writer promises, so the test cannot pass because both sides share a bug.
- **Sharing is asserted from the bytes.** A shared-pool fixture is documented as shared by
  its source text only; the test asserts the sharing independently from the fixture bytes.

## Source Files

- testkit/pom.xml - the module descriptor: `annotate4j-classfile-testkit`, the project as a compile dependency, the seven pinned artifacts as test-scoped optional dependencies
- testkit/src/main/java/annotate4j/classfile/ClassFileFixtures.java - compiled, edited, loaded and byte-built class files
- testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java - class files with a shared constant pool entry
- testkit/src/main/java/annotate4j/classfile/JarFixtures.java - jar descriptions, extra fields, signing
- testkit/src/main/java/annotate4j/classfile/JarComparison.java - independent comparison of two jars
- testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java - the corpus, its sources and lookups
- testkit/src/main/java/annotate4j/classfile/tests/corpus/CompiledSources.java - the compiled sources of the corpus
- testkit/src/main/java/annotate4j/classfile/tests/corpus/SynthesizedFiles.java - the byte-written corpus files
- testkit/src/main/java/annotate4j/classfile/tests/corpus/LoaderWarnings.java - the silencer for the loader's injection warnings

## Related Documentation

- [testkit Functions](../../functions/testkit.md) - what the module does from the user's side
- [testkit Design Index](../testkit.md) - the design index of the module
