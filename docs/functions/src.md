# Class File Entry Points, Root Model and Committed Fixtures

This module holds the pieces of `annotate4j-classfile` that sit above the focused structure
packages: the `StructureDescriptor` of the format (`annotate4j.classfile.ClassFileDescriptor`),
the `loader` and `dump` packages that read a `.class` file into the model and write it back
byte for byte, the `version` package (`ClassFileVersion` and the `@Since` annotation that dates
every structure), the root of the object model in `annotate4j.classfile.structure`
(`ClassFile`, `Field`, `Method`, their shared helper structures and the two interfaces
`HasAttributeList` / `HasDescriptorIndex`), the committed class file fixture directories under
`testkit/src/main/resources/classfile`, the testkit's own TestNG tests, and the JDK 24
differential test (`src/test/java-jdk24`) with the `jdk24-differential` Maven profile of
`pom.xml`. The build is split in two Maven projects (`pom.xml` and `testkit/pom.xml`): the
model jar is installed first, then `testkit` (which depends on it), then the model build runs
with the testkit jar and the seven pinned corpus artifacts as test-scoped dependencies.

## Documents

- [Class File Loading and Dumping](./src/01-class-file-loading-and-dumping.md) - `ClassFileDescriptor`, the `EntrySizeSupportLoader` / `EntrySizeDumpBuilder` pair, `ClassFileLoader` and `OperationListLoader`
- [Root Class File Structure Model](./src/02-class-file-structure-model.md) - `ClassFile`, `Field`, `Method` and the shared table structures of `annotate4j.classfile.structure`
- [Class File Version Model](./src/03-class-file-version-model.md) - `ClassFileVersion`, the preview window and the `@Since` annotation
- [Committed Class File Fixtures](./src/04-committed-classfile-fixtures.md) - the fixture directories of `testkit/src/main/resources/classfile` and their `ORIGIN.md`
- [JDK 24 Differential Test](./src/05-jdk24-differential-test.md) - the optional `java.lang.classfile` comparison oracle and its Maven profile
- [Testkit Fixture Tests](./src/06-testkit-fixture-tests.md) - the TestNG tests of the testkit fixtures in `testkit/src/test`

## Design

- [Design Index](../design/src.md) - design documents of the loading/dumping entry points and the version model
