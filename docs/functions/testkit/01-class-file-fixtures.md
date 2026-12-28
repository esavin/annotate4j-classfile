# Class File Fixtures Function

## Description

`ClassFileFixtures` produces class files for the tests: it compiles Java sources at run
time with the system Java compiler, edits a copy of a class file at the byte level (the
version bytes, any `u2`), loads bytes through the loader of the project, runs every
validation rule over a file, and assembles class files byte by byte through the nested
`ClassFileBuilder` when no compiler writes the structure under test. Its helpers are used
by the corpus (`Corpus`, `CompiledSources`) and by the model, dump and validation tests of
the suite.

## Key Features

- Compiling sources in memory or into a temporary directory, with the options of the
  caller, failing with the compiler output when they do not compile.
- A preview class file format fixture (`<major>.65535`) for JDK releases 21 through 25;
  the fixture returns `null` on any other release.
- Non-destructive byte surgery: `withVersion` and `withU2` return a copy, the input array
  is never changed.
- Loading with `EntrySizeSupportLoader` and validating with `RuleBasedClassFileValidator`.
- `afterConstantPool` walks the constant pool tags of a file to find the offset where
  `access_flags` starts, so a test can reach the fields after the pool.
- `ClassFileBuilder` writes a public, super class `sample.Sample` (without interfaces)
  entry by entry: constant pool entries, fields, methods, class attributes, and a `Code`
  attribute for a member.

## Related Documentation

### Technical Details
- [Fixture and Corpus Architecture Design](../../design/testkit/01-fixture-and-corpus-architecture.md) - how the helpers and the corpus fit together

### Source Files
- testkit/src/main/java/annotate4j/classfile/ClassFileFixtures.java - the whole capability

### Related Functions
- [Shared Pool Fixtures](./02-shared-pool-fixtures.md) - class files whose constant pool entry is shared by two roles
- [Corpus Sources](./05-corpus-sources.md) - the corpus that consumes the compiled fixtures

## Implementation Notes

Compilation and byte surgery:

```java
public static final int VERSION_OFFSET = 4;
public static Path compileDirectory(Map<String, String> sources, String... options) throws IOException
public static byte[] compile(String name, String source, String... options) throws IOException
public static byte[] compilePreview(String name) throws IOException
public static byte[] withVersion(byte[] classFile, int major, int minor)
```

`compileDirectory` always passes `-encoding UTF-8` and `-d <temp>/classes` to the compiler,
and throws `IOException` with the captured error output when the compiler returns a
non-zero result; a runtime without `ToolProvider.getSystemJavaCompiler()` raises
`IllegalStateException`. `compile` compiles `<name>.java` and reads back `<name>.class`.

Loading, validation and pool navigation:

```java
public static ClassFile load(byte[] classFile) throws FieldReadException
public static List<Violation> validate(byte[] classFile) throws FieldReadException
public static List<Violation> validate(ClassFile classFile)
public static List<Violation> ofRule(List<Violation> violations, String ruleId)
public static int u2(byte[] classFile, int offset)
public static byte[] withU2(byte[] classFile, int offset, int value)
public static int afterConstantPool(byte[] classFile)
public static byte[] minimalClassFile(int major, int minor) throws IOException
```

`afterConstantPool` throws `IllegalArgumentException` for a pool tag it does not know and
skips the second position of `CONSTANT_Long_info` and `CONSTANT_Double_info`.
`minimalClassFile` writes the magic number, the given version and zero counters (only
`constant_pool_count` is 1, so the pool is empty).

The builder writes the shared structures itself:

```java
public int entry(byte[] bytes)
public int utf8(String value)
public int constant(int tag, int value)
public int wideConstant(int tag, long value)
public int classEntry(int nameIndex)
public int string(int stringIndex)
public int reference(int tag, int classIndex, int nameAndTypeIndex)
public int nameAndType(int nameIndex, int descriptorIndex)
public int methodHandle(int referenceKind, int referenceIndex)
public int methodType(int descriptorIndex)
public int dynamic(int tag, int bootstrapMethodAttrIndex, int nameAndTypeIndex)
public int module(int nameIndex)
public int packageEntry(int nameIndex)
public ClassFileBuilder accessFlags(int flags)
public Member field(int accessFlags, String name, String descriptor)
public Member method(int accessFlags, String name, String descriptor)
public ClassFileBuilder attribute(String name, byte[] info)
public ClassFileBuilder attribute(String name, int declaredLength, byte[] info)
public byte[] build(int major, int minor) throws IOException
```

`wideConstant` occupies two pool positions, and `build` adds that count to
`constant_pool_count`. `Member` (inner class of the builder) offers the same two
`attribute` overloads plus `code(byte[] code)`, which writes a `Code` attribute with
`max_stack` and `max_locals` of 8, an empty exception table and no sub-attributes. The
`attribute` overload that takes a `declaredLength` writes the body as given after that
length, which is how the attribute-length validation rule is exercised.
