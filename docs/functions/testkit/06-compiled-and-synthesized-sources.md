# Compiled and Synthesized Corpus Sources Function

## Description

The two source families that extend the corpus beyond real jars and committed fixture
directories. `CompiledSources` compiles, once per JVM and for the running JDK, one source
per release from `--release 8` up to `Corpus.release()`, a Java 7 source with the `javac` of
a JDK 17 (class file version 51.0), and a preview source that gives `69.65535`; its sources
also carry the constructs the specification coverage tests need — every `target_type` of
table 4.7.20-A, every `element_value` tag, the attributes of a record component.
`SynthesizedFiles` writes the two class files no compiler emits: a class with a
`CONSTANT_Dynamic_info` loaded by `ldc`, and a `module-info` with `ModulePackages` and
`ModuleMainClass`.

## Key Features

- One corpus source per accepted release, named `compiled --release <N>`, each compiled
  with `-g` and a source that exercises the features of that release (lambdas and method
  references, `var`, nestmates, switch expressions, text blocks, records and patterns,
  sealed types, record patterns and pattern switch, flexible constructor bodies).
- Release 8 additionally carries the type-use source (`TYPE_USE_8`) and the
  `element_value` source (`ALL_VALUES_8`); release 16 additionally carries the record
  component source (`RECORD_COMPONENTS_16`).
- Release 9 compiles a `module-info.java`; releases without a feature of their own get a
  plain class, where only the class file version is the point.
- Class file version 51.0 comes from an out-of-process `javac` of the JDK 17 home that
  `Corpus.jdk17Home()` finds; the source exists only when such a JDK is present.
- `69.65535` comes from the preview source of Java 25, added only when the running JDK is
  release 25.
- `SynthesizedFiles` produces two corpus files, a class file for the class `sample.Condy`
  (version 55.0) and a module descriptor `module-info` (version 53.0), both following the
  JVM specification so that they load and validate like any other file.

## Related Documentation

### Technical Details
- [Fixture and Corpus Architecture Design](../../design/testkit/01-fixture-and-corpus-architecture.md) - the source families and their caching

### Source Files
- testkit/src/main/java/annotate4j/classfile/tests/corpus/CompiledSources.java - the compiled sources and their sources' text
- testkit/src/main/java/annotate4j/classfile/tests/corpus/SynthesizedFiles.java - the two byte-written class files

### Related Functions
- [Corpus Sources](./05-corpus-sources.md) - the `Source` interface, `CorpusFile`, `release()` and `jdk17Home()`
- [Class File Fixtures](./01-class-file-fixtures.md) - `compileDirectory`, used for the in-process compilations

## Implementation Notes

`CompiledSources` is package-private and exposes one entry point:

```java
static List<Source> compiledSources()
```

In-process compilations are `CompiledSource` instances, which call
`ClassFileFixtures.compileDirectory(sources, options)` and walk the output directory for
`.class` files; the Java 7 source is a `JavacProcessSource`, which writes the sources to a
temporary directory and runs the `javac` of the JDK 17 home as a process with
`-encoding UTF-8 -Xlint:-options --release 7 -g`, failing with the compiler output on a
non-zero exit. Both cache their file list, so the compilation happens at most once per
JVM.

`SynthesizedFiles` implements `Corpus.Source` with the name `synthesized`. Its private
`Pool` helper builds constant pool entries (utf8, class, reference, name and type, method
handle, dynamic, module, package) and writes them with a `constant_pool_count` of
`entries.size() + 1`. `condy()` writes a public static `bootstrap` method, a static `read`
method whose code is `ldc #dynamic; pop; ireturn`, and a `BootstrapMethods` attribute with
one bootstrap method (a `MethodHandle` of kind 6 to the static method of the class itself).
`moduleInfo()` writes `ACC_MODULE`, a `Module` attribute requiring `java.base` without
`ACC_STATIC_PHASE`, a `ModulePackages` attribute and a `ModuleMainClass` attribute.
