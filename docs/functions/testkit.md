# Testkit

The `testkit` module is the test-scoped support library of `annotate4j-classfile`, packaged
as the `annotate4j-classfile-testkit` jar (`testkit/pom.xml`) and consumed by the test tree
as a test dependency. It has two halves. The fixture layer, in package
`annotate4j.classfile`, makes class files and jars on demand: compiling Java sources at run
time with the system compiler, replacing the version or a `u2` of a copy of a file, loading
bytes through the project loader, validating them with every rule, building a class file
byte by byte when no compiler writes the structure under test, producing class files whose
constant pool entry is shared by two roles, describing jars entry by entry (with manifest,
extra fields, multi-release entries and signing), and comparing two jars without reusing
the jar writer. The corpus layer, in package `annotate4j.classfile.tests.corpus`, collects
the class files the corpus tests share into named sources — the pinned test-scoped
artifacts read as zip bytes, the committed fixture directories, the sources compiled for
every accepted release, and two byte-written files — and builds them once per JVM.

## Documents

- [Class File Fixtures](./testkit/01-class-file-fixtures.md) - compile, edit, load, validate and byte-build class files
- [Shared Pool Fixtures](./testkit/02-shared-pool-fixtures.md) - class files whose constant pool entry is named by two roles
- [Jar Fixtures](./testkit/03-jar-fixtures.md) - jars described entry by entry, manifests, extra fields, signing and verification
- [Jar Comparison](./testkit/04-jar-comparison.md) - an independent comparison of two jars at the level the writer promises
- [Corpus Sources](./testkit/05-corpus-sources.md) - the shared class file corpus, its sources, artifacts and the loader warning silencer
- [Compiled and Synthesized Corpus Sources](./testkit/06-compiled-and-synthesized-sources.md) - the sources compiled per release and the files written byte by byte

## Design

- [Testkit Design](../design/testkit.md) - design index: the module's components, source families and decisions
