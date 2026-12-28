# Constant Pool and Type Helpers Function

## Description

Three small helpers resolve references and render descriptor text: `ConstantPoolUtils` looks up
a string in the constant pool list by its one-based index, `TypeDecoder` turns a descriptor
fragment into the Java type name it denotes, and `TypeListIterator` splits the type arguments
of a generic descriptor into one token at a time. They are the plain (non-`Optional`) side of
the package: they work on already-loaded structures and answer a value or throw.

## Key Features

- `ConstantPoolUtils.getStringByIndex(int index, List<ConstantPoolItem> constantPoolList)` →
  `public static String getStringByIndex(int index, List<ConstantPoolItem> constantPoolList)`:
  the text a constant pool index refers to, read as `constantPoolList.get(index - 1)`.
- `ConstantPoolUtils.getClassNameByIndex(int index, List<ConstantPoolItem> constantPoolList)` →
  `public static String getClassNameByIndex(int index, List<ConstantPoolItem> constantPoolList)`:
  the same text with every `/` replaced by `.`.
- `TypeDecoder.decodeType(String t)` → `public String decodeType(String t)`: `""` for `null`, the
  Java keyword for a base type letter, an array suffix `[]` for each leading `[`, and the class
  name for `L … ;` with its type arguments decoded; anything else is returned as it is.
- `TypeDecoder.primitiveTypes` → `public static Map<String, String>`: the eight base type
  letters mapped to `byte`, `char`, `double`, `float`, `int`, `long`, `short`, `boolean`.
- `TypeListIterator` implements `Iterator<String>` over the text of a type argument list —
  `public TypeListIterator(String s)`, `next()` takes one token and `remove()` throws
  `UnsupportedOperationException`.

## Related Documentation
### Source Files
- src/main/java/annotate4j/classfile/utils/ConstantPoolUtils.java - `getStringByIndex` and
  `getClassNameByIndex`
- src/main/java/annotate4j/classfile/utils/TypeDecoder.java - `decodeType`, `decodeObjectType`,
  `decodeSignature` and the `primitiveTypes` map
- src/main/java/annotate4j/classfile/utils/TypeListIterator.java - the token iterator that
  splits generic arguments
- src/main/java/annotate4j/classfile/structure/Method.java - builds a generic signature
  fragment with `ConstantPoolUtils.getStringByIndex(idx, constantPoolList)`

### Related Functions
- [Modified UTF-8 Codec](./01-modified-utf8.md) - the encoder/decoder behind the
  `Utf8Info` text `getStringByIndex` returns
- [Descriptors and Signatures](./02-descriptors-and-signatures.md) - the grammar-driven readers
  and rewriters of descriptor and signature texts

## Implementation Notes

`getStringByIndex` unwraps two item types: a `Utf8Info` yields its `getBytesStr()`, and a
`ClassInfo` is followed through its `getNameIndex()` recursively. Any other item type throws a
`RuntimeException` naming the class found. The index is one-based because the constant pool is
stored as a list in the order the file gives it, so the item at index `n` is at `n - 1`.

`decodeType` recurses: a leading `[` is stripped and `[]` appended to the decoding of the rest,
and `L … ;` is unwrapped into `decodeObjectType`, which keeps the class name before `<` and
replaces the generic part with `decodeSignature`'s result — the tokens of `TypeListIterator`
decoded one by one and joined with `, ` inside `<` and `>`. `TypeListIterator.findEndOfToken`
takes a base type letter as a token of one character, and otherwise scans for the `;` that
closes the token at nesting depth zero, or for the `>` that closes a type argument list at
depth zero.
