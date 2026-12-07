# Class File Loading and Dumping Function

## Description

Reads a Java class file into the object model of the project and writes the model back
to a stream. One model serves every class file version from 48.0 (Java 1.4) through 69.0
(Java 25) and the preview class files of these releases (minor version 65535): a file of
any of these versions is read into the same `ClassFile` structure, and
`dump(load(bytes))` reproduces the original bytes. The loading is driven by the
annotations of annotate4j-core (`@FieldOrder`, `@ContainerSize`, `@Inject`): a compact
description of the layout on the fields of the model classes, and a generic loader of
core that walks them.

## Key Features

- **One pair, one format.** `ClassFileDescriptor` is the `StructureDescriptor` of the
  class file format: `getLoader(InputStream)` hands out an `EntrySizeSupportLoader`,
  `getDumpBuilder(OutputStream)` an `EntrySizeDumpBuilder`. The pair must be used
  together — the standard `OutputStreamBuilder` of core rejects the placeholders of the
  constant pool (below). Neither the loader nor the dumper closes the stream it is
  given: the streams stay caller-owned.
- **The constant pool is a list with one element per position.** A `CONSTANT_Long_info`
  or `CONSTANT_Double_info` occupies two positions of the pool (the JVM specification,
  section 4.4.5), so the loaded `constantPoolList` of a `ClassFile` holds the entry at
  its own position and a `null` placeholder in the second. The loader stores both
  through the list element hook of core (`GenericLoader.addListElement`, overridden in
  `EntrySizeSupportLoader`; the annotation `@EntrySize` on the class of the entry says
  how many positions it takes), and the dumper skips the placeholders through its
  counterpart (`OutputStreamBuilder.writeListElement`, overridden in
  `EntrySizeDumpBuilder`). The size of the list is `constant_pool_count - 1`, the size
  the dumper verifies against the counter before writing the list.
- **The boundary of every attribute is checked while it is read.** Every
  `attribute_info` of the model is an element of a `List<Attribute>` and must consume
  exactly `attribute_length` bytes after its six header bytes. The hook
  `readContainerEntry` of `EntrySizeSupportLoader` compares the bytes an attribute
  consumed with that number; a mismatch is a managed `FieldReadException` that names the
  attribute, its offset in the stream and both byte counts — instead of a stream that is
  desynchronized and fails much later or, worse, succeeds with corrupted data. The
  check covers the nested attributes of `Code` and `Record` too.
- **An unknown attribute does not make a file unreadable.** An attribute whose name the
  specification does not define is read into `UnknownAttribute`, which keeps its
  `attribute_length` bytes verbatim in `info` and writes them back unchanged (the JVM
  specification, section 4.7.1: a virtual machine must ignore what it does not
  recognize).
- **A `code[]` array that does not decode does not break the file.** The instruction list
  is a derived representation (see [Instruction Layer](./02-instruction-layer.md)): the
  raw `code[]` bytes of a `Code` attribute stay authoritative and are written back as
  they were read.
- **Strings are modified UTF-8.** `CONSTANT_Utf8_info` bytes are decoded by
  `ModifiedUtf8.decode` as the specification defines them (section 4.4.7): the null
  character as `C0 80`, a supplementary character as six bytes. A malformed sequence
  decodes to `U+FFFD` and never breaks the load; the raw bytes are what the file is
  written back from.
- **Unsigned `u2` in a signed `short`.** The model keeps every `u2` of the file — a
  version, a counter, a constant pool index — in a `short`. Core reads a `short` counter
  as the unsigned `u2` it is (a constant pool of up to 65 534 entries, a
  `CONSTANT_Utf8_info` of up to 65 535 bytes), and whoever addresses the pool masks the
  index: `index & 0xFFFF`, as `ConstantPoolItem.getConstantPoolEntry` does.
- **The pool travels down the graph.** The constant pool list is injected into the
  nested structures with `@Inject(fieldName = "constantPoolList")` and is kept by every
  structure that has a `setConstantPoolList` setter — the pool entries, the attributes,
  the fields and methods, the instructions. Core logs one WARNING per load tree for a
  structure that legitimately has no such setter (`LineNumberTable`, for example); the
  warnings are expected and are silenced by the corpus tests.
- **Byte-exact round trip.** For every file of the test corpus — 2600+ class files of
  every version from 48.0 to 69.0 and of the preview releases — the dump of the load is
  equal to the original bytes, and the sweep of the whole image of the running JDK
  (27 000+ class files, the CI job `jdk-image`) gives the same result.
- **Reading a file by name and the two handlers.** `ClassFileLoader(String fileName)` is
  a `Loader` over a file. `ClassHandler.processFile(String inputFileName, String
  outputFileName)` reads one file, prints the signature of every method through
  `PrintMethodSignatureWorker` and writes the file back. `JarHandler.processJar(String
  inputJar, String outputJar)` goes through the entries of a jar in their order: a class
  file is loaded, passed through the workers added with `addWorker(Worker)` and dumped
  again, any other entry is copied; the output entries are written as new
  `ZipEntry(name)`s, so the time, the comment and the extra fields of the input entries
  are not carried over.

## Related Documentation

### Technical Details
- [One Model for Every Version](../design/01-one-model-for-every-version.md) - why one model serves every version and what the loader does with a file it does not fully understand
- [Test Corpus](../design/02-test-corpus.md) - the files the round trip is proven on

### Source Files
- src/main/java/annotate4j/classfile/ClassFileDescriptor.java - the `StructureDescriptor`: pairs the loader with the dumper
- src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java - the loader: the list element hook of the constant pool and the attribute boundary check
- src/main/java/annotate4j/classfile/dump/EntrySizeDumpBuilder.java - the dumper: skips the placeholders of the constant pool
- src/main/java/annotate4j/classfile/loader/ClassFileLoader.java - a loader over a file name
- src/main/java/annotate4j/classfile/structure/ClassFile.java - the root of the model: the sixteen ordered items of the `ClassFile` structure
- src/main/java/annotate4j/classfile/structure/Field.java - the `field_info` structure
- src/main/java/annotate4j/classfile/structure/Method.java - the `method_info` structure
- src/main/java/annotate4j/classfile/structure/attribute/Attribute.java - the base of every attribute: the six header bytes and the selection of the class by name
- src/main/java/annotate4j/classfile/structure/attribute/UnknownAttribute.java - an attribute the specification does not define, kept verbatim
- src/main/java/annotate4j/classfile/structure/annotation/EntrySize.java - how many positions of the constant pool an entry takes
- src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolItem.java - the base of the pool entries; the masked access to the pool
- src/main/java/annotate4j/classfile/structure/constantpool/Utf8Info.java - a `CONSTANT_Utf8_info`: raw bytes and the decoded string
- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the decoding of modified UTF-8 (section 4.4.7)
- src/main/java/annotate4j/classfile/handler/ClassHandler.java - one file in, the signatures printed, the file written back
- src/main/java/annotate4j/classfile/handler/JarHandler.java - a jar through the workers
- src/main/java/annotate4j/classfile/worker/PrintMethodSignatureWorker.java - prints the signature of every method
- src/test/java/annotate4j/classfile/tests/corpus/RoundTripTest.java - TestNG test: every file of the corpus round-trips byte for byte
- src/test/java/annotate4j/classfile/dump/EntrySizeDumpBuilderTest.java - TestNG test: when a `null` of the pool is a placeholder
- src/test/java/annotate4j/classfile/loader/AttributeBoundaryTest.java - TestNG test: an attribute that does not occupy `attribute_length` bytes fails the load with a managed exception
- src/test/java/annotate4j/classfile/tests/ClassFileDescriptorDumpTest.java - TestNG test: a loaded file is writable through the descriptor
- src/test/java/annotate4j/classfile/tests/ConstantPoolRoundTripTest.java - TestNG test: the placeholders of `CONSTANT_Long_info` and `CONSTANT_Double_info`
- src/test/java/annotate4j/classfile/tests/LargeConstantPoolRoundTripTest.java - TestNG test: a pool of more than 32 767 entries
- src/test/java/annotate4j/classfile/tests/LongUtf8RoundTripTest.java - TestNG test: a `CONSTANT_Utf8_info` of 40 000 bytes
- src/test/java/annotate4j/classfile/tests/UnknownAttributeTest.java - TestNG test: an undefined attribute is read and written back unchanged
- src/test/java/annotate4j/classfile/tests/Utf8DecodingTest.java - TestNG test: `U+0000` and a supplementary character decode correctly
- src/test/java/annotate4j/classfile/tests/MethodParametersTest.java - TestNG test: `parameters_count` is a `u1`

### Related Functions
- [Instruction Layer](./02-instruction-layer.md) - the instruction list `CodeAttribute` derives from the `code[]` it reads
- [Validator](./03-validator.md) - checks the model this function reads against the specification

## Implementation Notes

The example below reads its own class file from the class path, writes it back and
compares the bytes. It is compiled and executed by `DocumentationTest`
(`src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java`), so it always
matches the current public API:

```java
import annotate4j.classfile.ClassFileDescriptor;
import annotate4j.classfile.structure.ClassFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.Arrays;

public class LoadAndDumpExample {

    public static void main(String[] args) throws Exception {
        // The class file of this example, read from the class path.
        byte[] bytes;
        try (InputStream in = LoadAndDumpExample.class.getResourceAsStream("LoadAndDumpExample.class")) {
            bytes = in.readAllBytes();
        }

        ClassFileDescriptor descriptor = new ClassFileDescriptor();

        // 1. Load. The loader reads from the stream it is given and never closes it.
        ClassFile classFile;
        try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
            classFile = (ClassFile) descriptor.getLoader(in).load();
        }

        // 2. Dump. The dumper writes to the stream it is given and never closes it.
        byte[] written;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            descriptor.getDumpBuilder(out).dump(classFile);
            written = out.toByteArray();
        }

        if (!Arrays.equals(bytes, written)) {
            throw new AssertionError("the round trip changed the class file: "
                    + bytes.length + " bytes read, " + written.length + " written");
        }
        System.out.println("round trip OK: " + written.length + " bytes, constant pool of "
                + classFile.getConstantPoolList().size() + " positions, version "
                + (classFile.getMajorVersion() & 0xFFFF) + "." + (classFile.getMinorVersion() & 0xFFFF));
    }
}
```

`EntrySizeSupportLoader` and `EntrySizeDumpBuilder` put the format logic of the pair
into two hooks each and leave the reading and writing to the generic loop of core:

```java
protected long addListElement(Field f, List list, Object element)       // the loader
protected Object readContainerEntry(Class clazz, Field f) throws FieldReadException
protected void writeListElement(Field f, List list, int index) throws IOException, FieldWriteException   // the dumper
static boolean isPlaceholder(List list, int index)
```

A caller that reads the model itself must read a `short` as the unsigned `u2` of the
file: a constant pool index of 32768 and above is negative as a `short`, and
`constantPoolList.get(index - 1)` addresses the wrong entry unless the index is masked
with `& 0xFFFF`.

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.loader, annotate4j.classfile.dump*
