# Loader and Dumper Architecture Design

## Overview

A `.class` file is read and written by annotate4j-core driven by the annotations of the
structure classes. The project adds four classes around that generic machinery:
`ClassFileDescriptor` is the `StructureDescriptor` of the format, `EntrySizeSupportLoader`
and `EntrySizeDumpBuilder` are the read and write side of the multi-position constant pool
entries, and `OperationListLoader` decodes the instruction list of a `Code` attribute. The
root of the model they work on is `annotate4j.classfile.structure.ClassFile` with `Field`,
`Method` and the small table structures.

## Architecture / Components

### ClassFileDescriptor — the descriptor

**File:** `src/main/java/annotate4j/classfile/ClassFileDescriptor.java`
**Purpose:** the entry point of the format: hands out the loader, the dump builder and the
structure class of a class file.
**API / Interface:**

```java
public class ClassFileDescriptor implements StructureDescriptor {
    public Loader getLoader(InputStream is) { return new EntrySizeSupportLoader(is); }
    public Class getStructureClass() { return ClassFile.class; }
    public String getShortDescription() { return "Java .class file structure"; }
    public DumpBuilder getDumpBuilder(OutputStream outputStream) {
        return new EntrySizeDumpBuilder(outputStream);
    }
}
```

### EntrySizeSupportLoader — positions of the constant pool

**File:** `src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java`
**Purpose:** extends `InputStreamLoader`; keeps the constant pool indexed by its positions in
the stream and checks the byte boundary of every attribute.
**API / Interface:**

```java
protected long addListElement(Field f, List list, Object element)
protected Object readContainerEntry(Class clazz, Field f) throws FieldReadException
```

`addListElement` reads the `@EntrySize` annotation of the element class, adds the element at
`EntrySize.index()` (counted from 1) and `null` in the other positions, and returns
`EntrySize.value()` positions consumed; an element without the annotation adds itself and
returns 1. `readContainerEntry` takes the stream position before and after the generic read
and, for an `Attribute`, requires `streamPosition() - start == 6 + attribute.getAttributeLength()`;
a mismatch raises a `FieldReadException` naming the attribute (resolved from the pool through
`attribute_name_index`, or `#<index>` when it cannot be resolved), the start offset and both
byte counts.

### EntrySizeDumpBuilder — the write side

**File:** `src/main/java/annotate4j/classfile/dump/EntrySizeDumpBuilder.java`
**Purpose:** extends `OutputStreamBuilder`; skips the `null` placeholders the loader stored.
**API / Interface:**

```java
protected void writeListElement(Field f, List list, int index) throws IOException, FieldWriteException
static boolean isPlaceholder(List list, int index)
```

`isPlaceholder` is true only for a `null` element that a neighbouring entry's `@EntrySize`
covers; it walks from the `null` position in both directions to the first non-null entry,
because the entry may sit before its placeholders (`@EntrySize(2, 1)`) or between them
(`@EntrySize(3, 2)`). Any other `null` is passed to the default path so the `OutputStreamBuilder`
null contract stays intact.

### OperationListLoader — offsets and lengths of instructions

**File:** `src/main/java/annotate4j/classfile/loader/OperationListLoader.java`
**Purpose:** reads the `code[]` array of a `Code` attribute as an `OperationList`.
**API / Interface:**

```java
public OperationListLoader(InputStream in, OperationList operationList)
protected Object readContainerEntry(Class clazz, Field f) throws FieldReadException
```

Before an instruction is read its offset is published in the root list
(`operationList.setCurrentOpcodeOffset((int) start)`), so `tableswitch` and `lookupswitch`
compute their padding while they are read; after the read the offset and the length are
stored on the instruction (`setOpcodeOffset`, `setOpcodeLength`). The only state is the root
list and the loader of the load — no static field — and core clones the loader for nested
structures with `super.clone()`, so every clone of a load shares the root list reference.

### Root of the model

**File:** `src/main/java/annotate4j/classfile/structure/ClassFile.java`
**Purpose:** the sixteen items of JVMS §4.1 in `@FieldOrder` order, with the lists sized by
`@ContainerSize` and the constant pool injected into `Field`, `Method` and the attributes.
**API / Interface:**

```java
@FieldOrder(index = 5)
@ContainerSize(fieldName = "constantPoolCount", corrector = -1)
@Inject(fieldName = "constantPoolList")
private List<ConstantPoolItem> constantPoolList = new ArrayList<>();
```

`Field` and `Method` implement `HasDescriptorIndex` and `HasAttributeList`;
`ClassFile.setMethodList` sets `thisClassIndex` and `majorVersion` on every method it stores,
because `this_class` is read before `methods` in field order.

## Design Decisions

- **One hook per format rule.** Both loaders override `readContainerEntry` only; the loop of
  `GenericLoader.readList` — size resolution, truncation and zero-progress detection, the
  class switch — belongs to annotate4j-core and is not copied, so every fix of core reaches
  the class file loader.
- **The boundary is checked per attribute.** Because an `attribute_length` mismatch
  desynchronizes everything read after the attribute, the loader reports it at the attribute
  itself as a managed `FieldReadException` instead of letting the next structure fail. The
  check covers nested attributes of `Code` and `Record` individually and through their parent.
- **Placeholders are values, not special cases.** The pool list has one element per position
  and its size equals `constant_pool_count - 1`; the dumper decides from the neighbouring
  entries whether a `null` is a placeholder, so the list never carries annotations or
  side tables.
- **Nothing static in a load.** The state of an instruction load lives in the loader and the
  root list, which makes concurrent loads independent.
- **The method-level metadata is filled in the setter.** `ClassFile.setMethodList` passes
  `thisClassIndex` and `majorVersion` directly, which replaces a per-list injection that
  produced one warning per method without a matching setter.
- **The build keeps the testkit out of the reactor.** `testkit/` compiles against the model
  jar and packages the committed fixtures, so the model jar is installed first, then the
  testkit jar, then the model build runs with the testkit and the seven pinned corpus
  artifacts as test-scoped dependencies (`pom.xml`, `testkit/pom.xml`).

## Source Files

- src/main/java/annotate4j/classfile/ClassFileDescriptor.java - the `StructureDescriptor` of the format
- src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java - positions of the pool and the attribute boundary
- src/main/java/annotate4j/classfile/loader/OperationListLoader.java - offset and length of every instruction
- src/main/java/annotate4j/classfile/loader/ClassFileLoader.java - file-name loader with a `main` entry point
- src/main/java/annotate4j/classfile/dump/EntrySizeDumpBuilder.java - skips placeholder elements
- src/main/java/annotate4j/classfile/structure/ClassFile.java - the root structure of the model
- src/main/java/annotate4j/classfile/structure/Method.java - method_info with flag printing and descriptor texts
- src/main/java/annotate4j/classfile/structure/Field.java - field_info with flag printing and descriptor texts
- pom.xml - the model build descriptor
- testkit/pom.xml - the testkit build descriptor

## Related Documentation

- [src Functions](../../functions/src.md) - what the module does from the user's side
- [src Design Index](../src.md) - the design index of the module
