# Corpus Sources Function

## Description

`Corpus` is the shared class file corpus of the tests: every file the corpus tests use,
grouped into named sources and built once per JVM. A source is a set of class files with
one origin — a test-scoped artifact jar read as zip bytes, a committed fixture directory
of `testkit/src/main/resources/classfile`, a set of sources compiled at run time, or a
synthesized file no compiler writes. `Corpus` also exposes the artifacts as paths, the
feature release the corpus compiles for, the home of a JDK 17 used for class file version
51.0, and the `CorpusFile` record that every source hands out. `LoaderWarnings` in the
same package is the suite's single silencer for the loader's injection warnings.

## Key Features

- A fixed, ordered list of sources: the seven pinned artifacts, the committed fixture
  directories, the compiled sources and the synthesized files.
- `files()` builds the corpus lazily and caches it; the build is synchronized so that
  concurrently running test classes see one corpus.
- The artifacts are located through a marker class on the class path and read as a zip;
  no class from a jar is ever loaded.
- Fixture directories are walked on disk when the class path holds a directory (`file:`)
  and read from the jar when it holds the testkit archive (`jar:`).
- A source caches its own files, so each compilation or zip read happens once.
- The corpus raises the default parallelism of the common fork-join pool to the number of
  available processors when the property is not set, because the corpus walks are the
  heavy part of the suite.

## Related Documentation

### Technical Details
- [Fixture and Corpus Architecture Design](../../design/testkit/01-fixture-and-corpus-architecture.md) - how the sources, the caches and the lazy build fit together

### Source Files
- testkit/src/main/java/annotate4j/classfile/tests/corpus/Corpus.java - the corpus, its sources, artifacts and lookups
- testkit/src/main/java/annotate4j/classfile/tests/corpus/LoaderWarnings.java - the silencer for the loader's injection warnings

### Related Functions
- [Compiled and Synthesized Corpus Sources](./06-compiled-and-synthesized-sources.md) - the sources compiled at run time and the files written byte by byte
- [Class File Fixtures](./01-class-file-fixtures.md) - `compileDirectory` and `u2` used by the sources and by `CorpusFile`

## Implementation Notes

The corpus API:

```java
public record CorpusFile(String origin, String path, byte[] bytes)
public interface Source { public String name(); public List<CorpusFile> files() throws IOException; }
public static List<Source> sources()
public static Map<String, Path> artifacts() throws IOException
public static synchronized List<CorpusFile> files() throws IOException
public static int release()
public static Optional<Path> jdk17Home()
```

`CorpusFile` derives the version of a file from its bytes with
`ClassFileFixtures.u2(bytes, ClassFileFixtures.VERSION_OFFSET)`: `minor()`, `major()`,
`version()` (written as `major.minor`) and `describe()` (`origin: path (version)`).

Sources: each artifact becomes an `ArtifactSource` named `artifact <name>`, whose files are
the sorted `.class` entries of the jar; each fixture directory becomes a `FixtureSource`
named `fixtures <directory>`; then the compiled sources and the synthesized files follow.
A source name is the `origin` of every `CorpusFile` it produces.

`artifacts()` resolves each of the seven artifacts of the corpus to the jar on the class
path that holds its marker class; a marker that is not inside a jar raises `IOException`.

`release()` is `Math.min(25, Runtime.version().feature())`, the highest `--release` the
compiled sources use. `jdk17Home()` looks for a JDK 17 whose `javac` accepts
`--release 7`, in this order: the system property `jdk17.home`, the environment variable
`JDK17_HOME`, `/usr/lib/jvm/java-17-openjdk-amd64`, and every directory of
`/usr/lib/jvm` whose name contains "17"; a candidate qualifies when it has both `bin/javac`
and a `release` file.

Silencing the loader warnings:

```java
public static LoaderWarnings silence()
public void close()
```

`LoaderWarnings` sets the `Logger` of `InputStreamLoader` to `Level.SEVERE` for the
duration of a try-with-resources block and restores the previous level on `close()`. Use
it around a load that would otherwise log one WARNING per nested instance without an
injected variable.
