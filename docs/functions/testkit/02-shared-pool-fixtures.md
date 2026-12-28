# Shared Pool Fixtures Function

## Description

`SharedPoolFixtures` builds class files in which one constant pool entry is named by two
different roles at once — the class name and a string constant, a field descriptor and a
string constant, a method reference and a lambda call site, an `ldc` string and a
bootstrap method argument. Such a shared entry is what a renaming mechanism must copy
rather than edit in place: an edit in place would change the other role with it. Each
fixture compiles a small source, loads it with the model, forces the sharing through the
model's setters and dumps the file, so the returned bytes are exactly what the model
writes back.

## Key Features

- Four fixtures covering the four sharing shapes: utf8 as class name and string,
  utf8 as field descriptor and string, a `NameAndType` shared by a member reference and an
  `InvokeDynamic` call site, and a `String` shared by `ldc` and bootstrap arguments.
- Public constants naming the classes and the shared texts of the fixtures, so a test can
  assert the sharing from the raw bytes on its own.
- Every fixture is compiled for the release its structures need (`--release 8` for the
  first three, `--release 17` for the record fixture).

## Related Documentation

### Technical Details
- [Fixture and Corpus Architecture Design](../../design/testkit/01-fixture-and-corpus-architecture.md) - how the fixtures are built and written back

### Source Files
- testkit/src/main/java/annotate4j/classfile/SharedPoolFixtures.java - the fixtures and their constants

### Related Functions
- [Class File Fixtures](./01-class-file-fixtures.md) - compilation, loading and dumping used by the fixtures

## Implementation Notes

The public constants and entry points:

```java
public static final String CLASS_NAME_AND_STRING_CLASS = "pkg/Named";
public static final String DESCRIPTOR_AND_STRING_CLASS = "pkg/Described";
public static final String SHARED_DESCRIPTOR = "Ljava/lang/String;";
public static final String NAME_AND_TYPE_CLASS = "pkg/Site";
public static final String STRING_CLASS = "pkg/Point";
public static final String SHARED_STRING = "x;y";
public static byte[] classNameAndString() throws IOException
public static byte[] descriptorAndString() throws IOException
public static byte[] nameAndTypeOfMemberAndCallSite() throws IOException
public static byte[] stringOfLdcAndBootstrapArgument() throws IOException
```

All four go through the private pipeline `compiled(String topClass, String source,
Sharing sharing, String... options)`: compile with `ClassFileFixtures.compileDirectory`,
read the class bytes, load them with `ClassFileFixtures.load`, apply the sharing lambda
against the loaded model, and dump the model with `EntrySizeDumpBuilder` into a
`ByteArrayOutputStream`. `FieldReadException` and `FieldWriteException` are rewrapped as
`IOException`, so a fixture that cannot be read or written back fails loudly.

The sharing lambdas use the model setters — `StringInfo.setStringIndex`,
`InvokeDynamicInfo.setNameAndTypeIndex`, and the replacement of a
`BootstrapMethod`'s argument list — and each raises `IllegalStateException` when the
compiled source does not offer the structure it expects (for example when no lambda call
site or no method reference with the same name and descriptor is found). The helpers
`entry`, `utf8`, `field` and `sameNameAndType` resolve a pool index kept in a `short`
with `(index & 0xFFFF) - 1`.
