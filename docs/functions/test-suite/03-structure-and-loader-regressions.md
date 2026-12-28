# Class File Structure and Loader Regression Function

## Description
One class per defect-prone corner of the class file model: each test compiles a small source
at run time with the system Java compiler (or builds bytes by hand), loads it through
`EntrySizeSupportLoader`, writes it back through `EntrySizeDumpBuilder`, and checks one
specific invariant from the JVM specification. The set covers the constant pool, single
attributes, modified UTF-8, the attribute-length boundary, unknown attributes and the
structure descriptor.

## Key Features
- **Constant pool round trips** — `ConstantPoolRoundTripTest` covers the two-position
  entries of `@EntrySize`: a `CONSTANT_Long_info`/`CONSTANT_Double_info` is stored as the
  entry followed by a `null` placeholder, read by the list-element hook of
  `EntrySizeSupportLoader` and written by `EntrySizeDumpBuilder`.
  `LargeConstantPoolRoundTripTest` does the same for a pool with more than 32 767 entries
  whose indices are negative as signed shorts; `LongUtf8RoundTripTest` for a
  `CONSTANT_Utf8_info` longer than 32767 bytes.
- **UTF-8 decoding** — `Utf8DecodingTest` checks that `getBytesStr()` of a `Utf8Info`
  decodes modified UTF-8 (the null character as `C0 80`, six bytes for a supplementary
  character), while the raw bytes still round-trip.
- **Attribute shapes** — `MethodParametersTest` pins `parameters_count` as a `u1`;
  `ModuleAttributeTest` pins `provides` as a table of `provides_index`,
  `provides_with_count` and `provides_with_index[]`; `CodeAttributeErrorTest` checks that a
  `code[]` that does not parse keeps the raw bytes authoritative, exposes the error through
  `getOperationListError()` with the offset of the failing instruction and logs one record
  at `FINE` on the `java.util.logging` logger of `CodeAttribute`.
- **Attribute boundary** — `loader/AttributeBoundaryTest` requires every `attribute_info`
  element of a `List<Attribute>` to consume exactly `attribute_length` bytes after its
  header, so a wrong field width cannot desynchronize the stream silently.
- **Unknown attributes** — `UnknownAttributeTest` loads class files that carry attributes
  the specification does not define (the JDK image keeps `ModuleTarget`,
  `ModuleHashes`, `ModuleResolution`) and requires them to remain readable and
  re-writable.
- **Placeholder rule** — `dump/EntrySizeDumpBuilderTest` covers
  `EntrySizeDumpBuilder.isPlaceholder(pool, index)`: a `null` is a placeholder exactly when
  a neighbouring multi-position entry covers that position.
- **Descriptor dump and injection** — `ClassFileDescriptorDumpTest` requires
  `ClassFileDescriptor.getDumpBuilder` to return a builder that can write a pool
  containing `null` placeholders; `ThisClassIndexInjectionTest` attaches a
  `java.util.logging.Handler` and asserts that loading logs no
  `Can not inject variable 'thisClassIndex'` warning while every method still knows the
  index of its class.
- **Unsigned pool operands** — `UnsignedPoolIndexTest` calls `toString()` of every
  instruction class with a pool operand at index 128 and 32768 and above, against a
  synthetic pool, so a signed operand is never used unmasked.
- **Structure descriptor** — `ClassFileValidatorTest` runs the core `Validator`
  (`ValidatorImpl.validate(ClassFile.class)`) over the structure annotations.

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - run-time compilation and fixture usage
### Source Files
- src/test/java/annotate4j/classfile/tests/ConstantPoolRoundTripTest.java - two-position pool entries
- src/test/java/annotate4j/classfile/tests/LargeConstantPoolRoundTripTest.java - a pool above 32 767 entries
- src/test/java/annotate4j/classfile/tests/LongUtf8RoundTripTest.java - a UTF-8 constant above 32767 bytes
- src/test/java/annotate4j/classfile/tests/Utf8DecodingTest.java - modified UTF-8 decoding of `Utf8Info`
- src/test/java/annotate4j/classfile/tests/MethodParametersTest.java - `MethodParameters` as a `u1` count
- src/test/java/annotate4j/classfile/tests/ModuleAttributeTest.java - the `provides` table of `Module`
- src/test/java/annotate4j/classfile/tests/CodeAttributeErrorTest.java - the `getOperationListError()` path
- src/test/java/annotate4j/classfile/tests/UnknownAttributeTest.java - attributes the specification does not define
- src/test/java/annotate4j/classfile/tests/UnsignedPoolIndexTest.java - unsigned pool operands in `toString()`
- src/test/java/annotate4j/classfile/tests/ClassFileDescriptorDumpTest.java - the descriptor dump builder
- src/test/java/annotate4j/classfile/tests/ThisClassIndexInjectionTest.java - no `thisClassIndex` injection warning
- src/test/java/annotate4j/classfile/tests/ClassFileValidatorTest.java - the core validator over `ClassFile`
- src/test/java/annotate4j/classfile/loader/AttributeBoundaryTest.java - `attribute_length` enforcement
- src/test/java/annotate4j/classfile/dump/EntrySizeDumpBuilderTest.java - the placeholder rule
### Related Functions
- [Corpus Round-Trip, Validation and Resilience Tests](./01-corpus-round-trip-and-resilience.md) - the same properties on real corpora
- [Instruction and Opcode Tests](./04-instruction-and-opcode-tests.md) - the instruction-side regressions
- [Class File Attributes](../classfile-attributes.md) - the attribute model these tests pin

## Implementation Notes
Most of these tests compile with `ToolProvider.getSystemJavaCompiler()` in a
`@BeforeClass` method and throw `SkipException` when no compiler is available, so the suite
degrades to a skip rather than an error on a JRE-only environment. Loads go through
`ClassFileFixtures.load` or a direct `EntrySizeSupportLoader` over a
`ByteArrayInputStream`, and the dumps through an `EntrySizeDumpBuilder` over a
`ByteArrayOutputStream`.
