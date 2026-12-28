# Attribute Model Design

## Overview

Every `attribute_info` of a class file is read through one object graph: the annotated fields of
`Attribute` and its subclasses say how many bytes the body has, and the name in the constant pool
says which subclass reads it. The model has no separate reader per attribute — the generic
field-order reader of `annotate4j.core` walks the declared fields, and the only attribute-specific
logic in the package is the name dispatch in `Attribute` and the derived instruction list of
`CodeAttribute`.

## Architecture / Components

### `Attribute` — the header and the dispatch

**File:** `src/main/java/annotate4j/classfile/structure/attribute/Attribute.java`
**Purpose:** reads the six header bytes shared by every attribute and selects the class that reads
the body, falling back to `UnknownAttribute` for undefined names.
**API / Interface:**

```java
public class Attribute implements HasInheritor<Attribute> {

    @FieldOrder(index = 1)
    private short attributeNameIndex;

    @FieldOrder(index = 2)
    private int attributeLength;

    @Override
    public Class<? extends Attribute> getInheritor() throws InheritorNotFoundException { … }

    @Override
    public Collection<Class<? extends Attribute>> getInheritors() {
        return inheritors;
    }
}
```

### The predefined attribute table

**File:** `src/main/java/annotate4j/classfile/structure/attribute/Attribute.java`
**Purpose:** the static map from the specification's attribute name (`"Code"`, `"Module"`,
`"ModulePackages"`, `"ModuleMainClass"`, …) to the class that reads that body; built in the static
initializer together with the `inheritors` collection the validators walk.
**API / Interface:**

```java
private static final Map<String, Class<? extends Attribute>> m = new HashMap<String, Class<? extends Attribute>>();
…
m.put("Module", ModuleAttribute.class);
m.put("ModulePackages", ModulePackagesAttribute.class);
m.put("ModuleMainClass", ModuleMainClassAttribute.class);
…
List<Class<? extends Attribute>> all = new ArrayList<Class<? extends Attribute>>(m.values());
all.add(UnknownAttribute.class);
inheritors = Collections.unmodifiableCollection(all);
```

### `UnknownAttribute` — the byte-exact fallback

**File:** `src/main/java/annotate4j/classfile/structure/attribute/UnknownAttribute.java`
**Purpose:** holds the body of an attribute the specification does not define as one `byte[] info`
sized by `attributeLength`, so it round-trips unchanged, and renders a name/length/hex preview.
**API / Interface:**

```java
@FieldOrder(index = 3)
@ContainerSize(fieldName = "attributeLength")
private byte[] info;

public String getName() { … }

@Override
public String toString() { … }
```

### `CodeAttribute` — the attribute with derived state

**File:** `src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java`
**Purpose:** reads the method body (`maxStack`, `maxLocals`, `code[]`, the exception table and the
nested attribute list) and derives an `OperationList` from `code[]`, recording the parse failure
instead of propagating it.
**API / Interface:**

```java
public class CodeAttribute extends Attribute implements HasAttributeList {
    private transient OperationList operationList;
    private transient FieldReadException operationListError;

    public void setCode(byte[] code) { … }
    public OperationList getOperationList() { … }
    public FieldReadException getOperationListError() { … }
}
```

### Nested structure rows

**File:** `src/main/java/annotate4j/classfile/structure/attribute/BootstrapMethod.java`,
`RecordComponentInfo.java`, `Parameter.java`, and the `module` sub-package
(`Requires.java`, `Exports.java`, `Opens.java`, `Provides.java`)
**Purpose:** the fixed-shape rows the attribute tables are made of; each is an annotated class of
`short` fields (and, where the row ends in an index array, a `List<Short>` sized by the count field
just before it).
**API / Interface:**

```java
@FieldOrder(index = 1)
private short exportsIndex;

@FieldOrder(index = 2)
private short exportsFlags;

@FieldOrder(index = 3)
private short exportsToCount;

@FieldOrder(index = 4)
@ContainerSize(fieldName = "exportsToCount")
private List<Short> exportsToIndex;
```

## Design Decisions

- **Dispatch by name, one class per predefined attribute.** The body layout is expressed as
  annotated fields and field order continues from the base header (subclasses start at index 3), so
  adding an attribute is adding a class plus one table entry.
- **Undefined attributes are read, not rejected.** `getInheritor()` returns
  `UnknownAttribute.class` for any name outside the table and throws `InheritorNotFoundException`
  only when `attribute_name_index` itself does not lead to a `CONSTANT_Utf8_info`; the raw `info`
  bytes keep the file lossless. `UnknownAttribute` is added to `inheritors` but not to the table,
  so it is never selected by a name of its own.
- **Counts are read before what they size.** Every variable-length part is a field annotated with
  `@ContainerSize(fieldName = "…")` naming the count field already read, including the raw arrays
  (`code` sized by `codeLength`, `info` and `debugExtension` sized by `attributeLength`).
- **Constant pool access is injected.** `Attribute` holds a `constantPoolList` and the nested
  attribute list of `CodeAttribute` is declared with `@Inject(fieldName = "constantPoolList")` so
  the nested attributes can resolve their own names.
- **Derived state never breaks the file.** `CodeAttribute` keeps `code[]` authoritative: when the
  instruction list cannot be decoded, `operationList` is `null` and `operationListError` explains
  the failure and its offset, instead of failing the read.
- **Version gating lives on the class.** Structures that appeared after 45.3 carry
  `@Since(major = …)`, which `annotate4j.classfile.version.ClassFileVersion` reads through
  `introducedIn(Class<?>)` / `defines(Class<?>)`; the attribute classes carry no version checks of
  their own.

## Source Files

- `src/main/java/annotate4j/classfile/structure/attribute/Attribute.java` - header fields, name table, dispatch
- `src/main/java/annotate4j/classfile/structure/attribute/UnknownAttribute.java` - the byte-exact fallback
- `src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java` - method body and derived instruction list
- `src/main/java/annotate4j/classfile/structure/attribute/ModuleAttribute.java` - the module attribute and its tables
- `src/main/java/annotate4j/classfile/structure/attribute/module/` - the `Requires`, `Exports`, `Opens` and `Provides` rows
- `src/main/java/annotate4j/classfile/structure/HasAttributeList.java` - the interface exposing a nested attribute list

## Related Documentation

- [classfile-attributes Functions](../../functions/classfile-attributes.md) - what the module does from the user's side
- [classfile-attributes Design Index](../classfile-attributes.md) - the design index of the module
