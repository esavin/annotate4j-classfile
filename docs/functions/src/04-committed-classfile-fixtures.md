# Committed Class File Fixtures Function

## Description

The directories under `testkit/src/main/resources/classfile` are the committed part of the
test corpus: class files of versions no running compiler can produce reliably — the 48.0
files of Java 1.4 and the preview class files of the JDK 14, 15, 16, 17 and 21 compilers.
Each directory holds the `.class` files, the Java sources they were compiled from under
`src/`, and an `ORIGIN.md` that records the compiler, the command line, the sha256 of every
class file and the preview structures observed on the bytes. The directories are packaged in
the `annotate4j-classfile-testkit` jar (`testkit/pom.xml`) and collected by the `Corpus` of
the testkit as fixture sources, so every corpus test loads them together with the artifact,
compiled and synthesized sources.

## Key Features

- One directory per class file version, named `major.minor`: `48.0`, `58.65535`, `59.65535`,
  `60.65535`, `61.65535` and `65.65535`.
- `48.0` (`era14/`, sources in `testkit/src/main/resources/classfile/48.0/src/era14/`): `Strict14` and `Plain14` compiled with
  `javac 1.8.0_514` at `-source 1.4 -target 1.4`; `Strict14` exercises `strictfp` methods,
  `assert` and the 1.4 class-literal idiom, `Plain14` neither.
- `58.65535` (`jdk14/`, sources in `testkit/src/main/resources/classfile/58.65535/src/jdk14/`): the preview format of Java 14, compiled by
  `javac 14.0.2`; `Record` attributes on the record classes and `MethodParameters` on the
  canonical constructors. JDK 14 marks every class of a `--enable-preview` compilation with
  minor version 65535, `Plain14` included.
- `59.65535` (`jdk15/`, sources in `testkit/src/main/resources/classfile/59.65535/src/jdk15/`): the preview format of Java 15, compiled by
  `javac 15.0.2`; `PermittedSubclasses` (first preview of sealed types), `Record` (second
  preview) and `NestHost` / `NestMembers`. JDK 15 marks every class of a preview compilation.
- `60.65535` (`jdk16/`, sources in `testkit/src/main/resources/classfile/60.65535/src/jdk16/`): the preview format of Java 16, compiled by
  `javac 16.0.2`; `PermittedSubclasses` (second preview, including a `non-sealed` class) and
  `Record`. JDK 16 marks every class of a preview compilation.
- `61.65535` (`jdk17/`, sources in `testkit/src/main/resources/classfile/61.65535/src/jdk17/`): the preview format of Java 17, compiled by
  `javac 17.0.21.1`; pattern matching for `switch` (its `invokedynamic` `typeSwitch`
  bootstrap). From JDK 17 on only the classes that use a preview feature carry minor version
  65535.
- `65.65535` (`jdk21/`, sources in `testkit/src/main/resources/classfile/65.65535/src/jdk21/`): the preview format of Java 21, compiled by
  `javac 21.0.13.1`; string templates (`Templates21`, `FMT` uses the preview-only
  `TemplateRuntime.processStringTemplate` bootstrap) and an unnamed class with an instance
  `main` (`Unnamed21`, stored at the directory root, no package, flags `ACC_FINAL,
  ACC_SUPER, ACC_SYNTHETIC`).
- The class files were not edited after compilation; the sources are written for this corpus
  under the licence of the project (Apache License, Version 2.0, see `NOTICE`).

## Related Documentation

### Source Files
- testkit/src/main/resources/classfile/48.0/ORIGIN.md - origin of the 48.0 fixtures
- testkit/src/main/resources/classfile/58.65535/ORIGIN.md - origin of the Java 14 preview fixtures
- testkit/src/main/resources/classfile/59.65535/ORIGIN.md - origin of the Java 15 preview fixtures
- testkit/src/main/resources/classfile/60.65535/ORIGIN.md - origin of the Java 16 preview fixtures
- testkit/src/main/resources/classfile/61.65535/ORIGIN.md - origin of the Java 17 preview fixture
- testkit/src/main/resources/classfile/65.65535/ORIGIN.md - origin of the Java 21 preview fixtures
- testkit/pom.xml - packages the resources into the `annotate4j-classfile-testkit` jar
### Related Functions
- [Corpus Sources](../testkit/05-corpus-sources.md) - the `Corpus` that collects these directories as fixture sources
- [Testkit Fixture Tests](./06-testkit-fixture-tests.md) - the tests of the testkit fixture layer

## Implementation Notes

Each `ORIGIN.md` gives the compiler archive and its sha256, the exact `javac` command line
(always with `-encoding UTF-8 -Xlint:-options -g -sourcepath src -d out`), the preview
structures seen on the bytes and a table of the sha256 of every `.class` file. The 59.65535
and 60.65535 notes record that the sealed group of sources is compiled in one invocation,
because those compilers cannot resolve the classes of a `permits` clause from the sourcepath.
The 58.65535, 59.65535 and 60.65535 notes point out that the whole `--enable-preview`
compilation carries minor version 65535, while the 61.65535 and 65.65535 notes point out that
from JDK 17 on only the classes using a preview feature do.

`testkit/pom.xml` declares `io.github.esavin:annotate4j-classfile-testkit:1.0` with
`annotate4j-classfile` as a compile dependency and the seven pinned corpus artifacts
(`lucene-core 2.9.4`, `guava r07`, `jsr305 3.0.2`, `commons-lang3 3.4`, `kotlin-stdlib 1.0.7`,
`jackson-core 2.18.3`, `snakeyaml 2.3`) as test-scoped, optional dependencies; the resources
of the jar are what the test suite of the model sees on its test class path.
