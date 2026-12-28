# Class File Loading and Dumping Function

## Description

Reading a `.class` file into the model and writing the model back to bytes byte for byte is
the primary capability of the library. `annotate4j.classfile.ClassFileDescriptor` is the
`StructureDescriptor` of the format: it returns `EntrySizeSupportLoader` for an `InputStream`,
declares `ClassFile` as the structure class and returns `EntrySizeDumpBuilder` for an
`OutputStream`. The pair exists because a `CONSTANT_Long_info` or `CONSTANT_Double_info`
occupies two positions of the constant pool: the loader keeps one element per position (the
entry followed by a `null` placeholder), and the dumper skips the placeholders. For a class
file the model covers, `dump(load(bytes))` reproduces the original bytes.

## Key Features

- `ClassFileDescriptor` exposes the four `StructureDescriptor` methods:
  `getLoader(InputStream is)`, `getStructureClass()`, `getShortDescription()`
  (`"Java .class file structure"`) and `getDumpBuilder(OutputStream outputStream)`.
- `EntrySizeSupportLoader` stores a constant pool entry at each position its `@EntrySize`
  annotation declares and returns the number of positions consumed; an entry without the
  annotation occupies one position.
- The loader verifies the boundary of every attribute: the bytes read for an `Attribute`
  must equal `6 + attribute.getAttributeLength()`, otherwise a `FieldReadException` names the
  attribute, its offset in the stream and both byte counts.
- `EntrySizeDumpBuilder` skips a `null` list element only when a neighbouring entry declares,
  through `@EntrySize`, positions that cover it; any other `null` keeps the default
  `OutputStreamBuilder` contract.
- `OperationListLoader` decodes the `code[]` array of a `Code` attribute into an
  `OperationList`: it publishes the current offset on the root list before each instruction
  (so `tableswitch` / `lookupswitch` resolve their padding) and stores the offset and the
  length on the instruction after it has been read.
- `ClassFileLoader` is a `Loader` over a file name with a `main(String[] args)` entry point
  that loads one `.class` file given on the command line.

## Related Documentation

### Technical Details
- [Loader and Dumper Architecture Design](../../design/src/01-loader-and-dumper-architecture.md) - how the descriptor, the two hooks and the attribute boundary check fit together
### Source Files
- src/main/java/annotate4j/classfile/ClassFileDescriptor.java - the `StructureDescriptor` of the `.class` format
- src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java - the loader with the `@EntrySize` and `attribute_length` hooks
- src/main/java/annotate4j/classfile/loader/OperationListLoader.java - the loader of an `OperationList`
- src/main/java/annotate4j/classfile/loader/ClassFileLoader.java - file-name loader and command line entry point
- src/main/java/annotate4j/classfile/dump/EntrySizeDumpBuilder.java - the dump builder that skips placeholders
### Related Functions
- [Root Class File Structure Model](./02-class-file-structure-model.md) - the `ClassFile` tree these classes read and write
- [Class File Version Model](./03-class-file-version-model.md) - the version of the file the loader reads

## Implementation Notes

The `ClassFileDescriptor` methods, copied from the source:

```java
public Loader getLoader(InputStream is) {
    return new EntrySizeSupportLoader(is);
}

public Class getStructureClass() {
    return ClassFile.class;
}

public String getShortDescription() {
    return "Java .class file structure";
}

public DumpBuilder getDumpBuilder(OutputStream outputStream) {
    return new EntrySizeDumpBuilder(outputStream);
}
```

The hook signatures of the two EntrySize classes:

```java
protected long addListElement(Field f, List list, Object element)
protected Object readContainerEntry(Class clazz, Field f) throws FieldReadException
protected void writeListElement(Field f, List list, int index) throws IOException, FieldWriteException
```

`EntrySizeSupportLoader` extends `InputStreamLoader` and `EntrySizeDumpBuilder` extends
`OutputStreamBuilder`; the reading loop itself (`GenericLoader.readList`) and the writing loop
belong to annotate4j-core. `EntrySizeSupportLoader.ATTRIBUTE_HEADER_BYTES` is `6` (the
`attribute_name_index` u2 plus the `attribute_length` u4), and the boundary check applies to
nested attributes of `Code` and `Record` as well, each checked on its own and again as part of
its enclosing attribute. When the loader counts no bytes (`streamPosition() < 0`, a loader over
a raw `DataInput`) the boundary check is skipped.

`EntrySizeDumpBuilder.isPlaceholder(List list, int index)` is package-private and walks from
the `null` position in both directions to the first non-null entry, because the entry may sit
before its placeholders (`@EntrySize(2, 1)`) or between them (`@EntrySize(3, 2)`).

`OperationListLoader` holds no static state: the root list and the loader of a load are the
whole state, so concurrent loads do not interfere. `ClassFileLoader.load()` delegates to the
`EntrySizeSupportLoader` created in its constructor and requires the file name as its only
argument.
