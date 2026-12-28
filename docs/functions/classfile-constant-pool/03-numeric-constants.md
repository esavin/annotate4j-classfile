# Numeric Constants Function

## Description

The numeric constants of the pool come in two widths. `FourByteNumberInfo` holds the four bytes of an
`IntegerInfo` or `FloatInfo` in a single `int` field; `EightByteNumberInfo` splits the eight bytes of
a `LongInfo` or `DoubleInfo` into `highBytes` and `lowBytes`. The two eight-byte structures are
marked `@EntrySize(value = 2, index = 1)` because the class file format gives them two positions of
the pool, the second of which is unusable and must never be a pool index.

## Key Features

- **Four-byte values.** `FourByteNumberInfo.getBytes()` / `setBytes(int)` carry the `bytes` item of
  `IntegerInfo` and `FloatInfo`.
- **Eight-byte values split in halves.** `EightByteNumberInfo.getHighBytes()` / `getLowBytes()` (and
  their setters) carry the `high_bytes` and `low_bytes` items of `LongInfo` and `DoubleInfo`.
- **Two-position pool layout.** The `@EntrySize(value = 2, index = 1)` class annotation tells the
  reader that the entry occupies two positions of the pool, with the entry itself at position 1.
- **Tag-only subclasses.** `IntegerInfo`, `FloatInfo`, `LongInfo` and `DoubleInfo` declare nothing but
  their superclass; the tag in `ConstantPoolItem` is what distinguishes them.

## Related Documentation

### Technical Details
- [Design doc](../../design/classfile-constant-pool/01-constant-pool-model-design.md) - design overview
### Source Files
- src/main/java/annotate4j/classfile/structure/constantpool/FourByteNumberInfo.java - shared `bytes` item of `IntegerInfo` and `FloatInfo`
- src/main/java/annotate4j/classfile/structure/constantpool/EightByteNumberInfo.java - `highBytes` / `lowBytes`, annotated `@EntrySize(value = 2, index = 1)`
- src/main/java/annotate4j/classfile/structure/constantpool/IntegerInfo.java - `CONSTANT_Integer_info` (tag 3)
- src/main/java/annotate4j/classfile/structure/constantpool/FloatInfo.java - `CONSTANT_Float_info` (tag 4)
- src/main/java/annotate4j/classfile/structure/constantpool/LongInfo.java - `CONSTANT_Long_info` (tag 5)
- src/main/java/annotate4j/classfile/structure/constantpool/DoubleInfo.java - `CONSTANT_Double_info` (tag 6)
- src/main/java/annotate4j/classfile/structure/annotation/EntrySize.java - the annotation the two-position layout is declared with
- src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java - the reader hook that stores the entry and its placeholder
### Related Functions
- [Constant Pool Container and Entry Indexing](./01-constant-pool-container-and-indexing.md) - the tag table these classes are registered in

## Implementation Notes

The values are kept exactly as the file stores them: `IntegerInfo` and `FloatInfo` share one `int`
item and the two eight-byte structures two `int` items, with no conversion to `float`, `long` or
`double` in this package. Reading the pair back into a value is left to the caller.

The two-position rule is enforced by `EntrySizeSupportLoader.addListElement(Field, List, Object)`:
an element whose class carries `@EntrySize` with `value() >= index()` is added `value()` times, at
position `index()` as itself and as `null` in every other position, and the method reports
`value()` as the number of positions consumed. This keeps the list aligned with the 1-based pool
indices — the position after a `LongInfo` or `DoubleInfo` is a `null` element that no index may
address — and the list size stays `constant_pool_count - 1`. The JVM specification section 4.4.5
cited in `EntrySize` is the source of the rule.
