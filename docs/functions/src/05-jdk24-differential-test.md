# JDK 24 Differential Test Function

## Description

`JdkClassFileDifferentialTest` (`src/test/java-jdk24/annotate4j/classfile/tests/corpus/`) is
the differential oracle of the project: every file of the corpus is read twice — by the model
of the project and by `java.lang.classfile`, the class file API of the JDK — and the two
readings are compared. It catches the errors a byte-exact round trip cannot see: a wrong split
of fields of the same total width reads and writes the same bytes. The test uses an API newer
than the release level of the project, so it compiles only in the optional `jdk24-differential`
Maven profile of `pom.xml` and needs a JDK 24 or newer.

## Key Features

- Compares, for every `Corpus.CorpusFile`: the size of the constant pool, the tag of every
  pool position (the second slot of a wide entry included), the names of the class file's
  attributes and of every field, method and `Code` attribute in table order, the number of
  fields and methods, and for every method with code the length of the `code[]` array and the
  offset and length of every instruction.
- A wrong `attribute_length` in either reader desynchronizes its attribute table, so the name
  sequences diverge; the model's decoded `OperationList` offsets and lengths are compared with
  `Instruction.sizeInBytes()` of the JDK parser.
- A file the model or the JDK parser refuses, or a `code[]` array the model cannot decode
  (`CodeAttribute.getOperationListError()`), is itself reported as a difference.
- The test asserts the corpus is not empty (`files > 1000`) and that no file differs; at most
  `MAX_REPORTED` (`20`) differences are printed in full, with one summary line
  `[differential] <n> corpus files compared with the java.lang.classfile reading: <n> differences`.
- The profile `jdk24-differential` is activated by the property of the same name, adds
  `src/test/java-jdk24` as a test source through `build-helper-maven-plugin` and sets
  `<testRelease>24</testRelease>` on `maven-compiler-plugin`.

## Related Documentation

### Source Files
- src/test/java-jdk24/annotate4j/classfile/tests/corpus/JdkClassFileDifferentialTest.java - the comparison of the model with `java.lang.classfile`
- pom.xml - the `jdk24-differential` profile that compiles and exposes the test
### Related Functions
- [Corpus Round-Trip, Validation and Resilience Tests](../test-suite/01-corpus-round-trip-and-resilience.md) - the byte-exact round trip the differential test complements
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - the loader and dumper compared against the JDK parser

## Implementation Notes

Run it on a JDK 24 or newer:

```
mvn test -Djdk24-differential -Dtest=JdkClassFileDifferentialTest
```

The profile is off by default, so the normal build stays on the Java 21 release declared in
the properties of `pom.xml`; run the next normal build with `clean` so that the class
compiled with release 24 does not linger in `target/test-classes`.

The comparison calls `ClassFileFixtures.load(file.bytes())` for the model and
`java.lang.classfile.ClassFile.of().parse(file.bytes())` for the JDK parser. The test runs
over the files of the original corpus; the renamed outputs of the renaming corpus are
compared in the `annotate4j-classfile-manipulator` repository.
