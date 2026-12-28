# Root Class File Structure Model Function

## Description

`annotate4j.classfile.structure` at the top level holds the object model of a class file's
chapter 4 header, members and member-level tables: `ClassFile` (the whole file),
`Field` and `Method` (the two member structures) together with the interfaces
`HasAttributeList` and `HasDescriptorIndex`, and the small table records the attributes
referred to — `ExceptionTable`, `InnerClass`, `LineNumberTable`, `LocalVariableTable` and
`LocalVariableTypeTable`. The classes are annotated with `@FieldOrder` / `@ContainerSize` /
`@Inject` of annotate4j-core; the loader fills the fields in declaration order and injects
the constant pool into each nested structure. All `u2` counters and indexes are stored as
primitive `short` (read as unsigned where an index is used).

## Key Features

- `ClassFile` carries the sixteen items of §4.1: `magic`, `minorVersion`, `majorVersion`,
  `constantPoolCount`, `constantPoolList`, `accessFlag`, `thisClassIndex`,
  `superClassIndex`, `interfacesCount`, `interfaceIndexList`, `fieldsCount`, `fieldList`,
  `methodsCount`, `methodList`, `attributesCount`, `attributeList`.
- `constantPoolList` is sized from `constantPoolCount` with `corrector = -1` and is the pool
  the nested fields, methods and attributes receive through `@Inject(fieldName = "constantPoolList")`.
- `ClassFile.setMethodList` propagates `thisClassIndex` and `majorVersion` to every `Method`
  it stores, so a method can name its class (`<init>`) and print its flags version-aware.
- `Field` and `Method` each expose `getAttributeList()` (from `HasAttributeList`) and
  `getDescriptorIndex()` (from `HasDescriptorIndex`), resolve names and descriptors through
  the constant pool, and render a human-readable `toString()`.
- `Method` prints the access flags through `getMethodAccessProperties()` with the value
  `0x0800` shown as `strictfp` only inside major versions 46 through 60; `getMethodName()`
  returns the class name for `<init>` and the empty string for `<clinit>`;
  `getReturnValue()` and `getMethodParams()` derive from the resolved descriptor;
  `getTypeList(String descriptor)` parses a descriptor into a `TypeList`.
- `Field.getType(String descriptor)` parses a descriptor into a `Type` through a fresh
  `InputStreamLoader` and returns `"UNKNOWN TYPE"` when the descriptor cannot be read.
- `ExceptionTable` holds `startPc`, `endPc`, `handlerPc`, `catchType`; `InnerClass` holds
  `innerClassInfoIndex`, `outerClassInfoIndex`, `innerNameIndex`, `innerClassAccessFlags`;
  `LineNumberTable` holds `startPc`, `lineNumber`; `LocalVariableTable` holds `startPc`,
  `length`, `nameIndex`, `descriptorIndex`, `index`; `LocalVariableTypeTable` holds
  `startPc`, `length`, `nameIndex`, `signatureIndex`, `index`.

## Related Documentation

### Technical Details
- [Loader and Dumper Architecture Design](../../design/src/01-loader-and-dumper-architecture.md) - how the annotations on these classes drive the loader and the dumper
### Source Files
- src/main/java/annotate4j/classfile/structure/ClassFile.java - the root structure of the format
- src/main/java/annotate4j/classfile/structure/Field.java - a field_info structure
- src/main/java/annotate4j/classfile/structure/Method.java - a method_info structure
- src/main/java/annotate4j/classfile/structure/HasAttributeList.java - `getAttributeList()`
- src/main/java/annotate4j/classfile/structure/HasDescriptorIndex.java - `getDescriptorIndex()`
- src/main/java/annotate4j/classfile/structure/ExceptionTable.java - an exception handler row
- src/main/java/annotate4j/classfile/structure/InnerClass.java - an `InnerClasses` row
- src/main/java/annotate4j/classfile/structure/LineNumberTable.java - a `LineNumberTable` row
- src/main/java/annotate4j/classfile/structure/LocalVariableTable.java - a `LocalVariableTable` row
- src/main/java/annotate4j/classfile/structure/LocalVariableTypeTable.java - a `LocalVariableTypeTable` row
### Related Functions
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - the loader and dumper that read and write these structures
- [Class File Version Model](./03-class-file-version-model.md) - `ClassFileVersion.of(ClassFile)` reads the version of this root

## Implementation Notes

The two interfaces are minimal:

```java
public interface HasAttributeList { public List<Attribute> getAttributeList(); }
public interface HasDescriptorIndex { public short getDescriptorIndex(); }
```

The propagation of `thisClassIndex` and the major version happens in
`ClassFile.setMethodList`:

```java
public void setMethodList(List<Method> methodList) {
    this.methodList = methodList;
    for (Method method : methodList) {
        if (method != null) {
            method.setThisClassIndex(thisClassIndex);
            method.setMajorVersion(majorVersion);
        }
    }
}
```

It is done in the setter because `this_class` (field order 7) is read before `methods`
(field order 14), and the direct call replaces a per-list `@Inject(fieldName = "thisClassIndex")`
that logged one warning per nested instance without a matching setter.

Flag printing: `Field.getFieldAccessProperties()` maps `0x0001` `public`, `0x0002` `private`,
`0x0004` `protected`, `0x0008` `static`, `0x0010` `final`, `0x0040` `volatile`, `0x0080`
`transient`, `0x4000` `ACC_ENUM`, `0x1000` `ACC_SYNTHETIC`. `Method` maps `0x0001` `public`,
`0x0002` `private`, `0x0004` `protected`, `0x0008` `static`, `0x0010` `final`, `0x0020`
`synchronized`, `0x0040` `ACC_BRIDGE`, `0x0080` `ACC_VARARGS`, `0x0100` `native`, `0x0400`
`abstract`, `0x0800` `strictfp`, `0x1000` `ACC_SYNTHETIC`.

`Method.toString()` renders `getMethodAccessProperties() + " " + getReturnValue() + " " +
getMethodName() + " (" + params + ")"` and appends ` throws ` with the names of the
`ExceptionsAttribute` entries. `Field.toString()` renders access properties, type name and
name. `LocalVariableTable.toString()` resolves its `nameIndex` and `descriptorIndex` to two
UTF-8 strings. `Field.getType` and `Method.getTypeList` log a `FieldReadException` at
`Level.FINE` and return `"UNKNOWN TYPE"` / `null` respectively when the descriptor cannot be
parsed. `Method.getMajorVersion()` and `getThisClassIndex()` return `Short` (nullable): a
hand-built method does not know either, and `getMethodAccessProperties()` keeps printing
`strictfp` for `0x0800` when the version is `null`.
