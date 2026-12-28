# Modified UTF-8 Codec Function

## Description

`annotate4j.classfile.utils.ModifiedUtf8` converts between the raw `bytes` of a
`CONSTANT_Utf8_info` structure and the Java string it stands for. The class file format stores
its strings in modified UTF-8 (the JVM specification, section 4.4.7), which differs from the
standard encoding in two points: the null character `U+0000` is written as `C0 80`, and a
supplementary character (above `U+FFFF`) as the two surrogate code units of its UTF-16 form,
three bytes each. Only the one-, two- and three-byte forms exist; the four-byte form of
standard UTF-8 is not recognized.

The class is a final utility class with private constructor and three static operations.

## Key Features

- `public static String decode(byte[] bytes)` — reads the bytes of the `bytes` item into a
  string; empty for no bytes, never `null`.
- `public static int byteLength(String text)` — the number of bytes the modified UTF-8 of a
  string takes, i.e. the value of the `length` item of the `CONSTANT_Utf8_info` structure that
  holds it. Throws `NullPointerException` when `text` is `null`.
- `public static byte[] encode(String text)` — the inverse of `decode` for every well-formed
  string, without the two-byte length (the bytes `java.io.DataOutputStream.writeUTF` writes).
  Throws `IllegalArgumentException` when the result would exceed the most a
  `CONSTANT_Utf8_info` structure can hold (its `length` is a u2), and `NullPointerException`
  when `text` is `null`.
- Decoding never throws on malformed input: a truncated multibyte sequence, a misplaced
  continuation byte, an unpaired surrogate code unit, an overlong form other than `C0 80` or
  a byte of the four-byte form becomes `U+FFFD` (the replacement character), and the byte that
  broke the sequence is decoded as the start of the next one.
- The valid byte forms are: `0xxxxxxx` for `U+0001..U+007F`, `110xxxxx 10xxxxxx` for
  `U+0000` (`C0 80` only) and `U+0080..U+07FF`, `1110xxxx 10xxxxxx 10xxxxxx` for
  `U+0800..U+FFFF` and for each surrogate code unit of a supplementary character.
- An isolated surrogate code unit is encoded the way `writeUTF` encodes it, as three bytes;
  `decode` reads such bytes as `U+FFFD`, so for them `decode(encode(s))` is not `s`.

## Related Documentation
### Source Files
- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the whole codec: `decode`,
  `byteLength`, `encode` and the private continuation helpers
- src/main/java/annotate4j/classfile/structure/constantpool/Utf8Info.java - decodes its `bytes`
  item through `ModifiedUtf8.decode(bytes)`
- src/main/java/annotate4j/classfile/structure/attribute/Attribute.java - decodes a string
  attribute through `ModifiedUtf8.decode`

### Related Functions
- [Constant Pool and Type Helpers](./04-constant-pool-and-type-helpers.md) - resolving
  `CONSTANT_Utf8_info` entries by index out of the constant pool list

## Implementation Notes

Decoding allocates a `char[]` of the same length as the input — a decoded string is never
longer than its bytes — and grows the count as it walks. `byteLength` mirrors `encode`'s own
byte counting (`1` byte below `0x80` except `U+0000`, `2` bytes below `0x800`, otherwise `3`),
so a caller can decide whether a structure can hold a derived text before `encode` refuses it.
The private helpers `continuation(byte[], int)` and `lowSurrogateAfter(byte[], int)` decide
what a byte prefix introduces, which is what lets the decoder keep its place after an invalid
sequence. Well-formedness is not judged here: whether a constant is well-formed is for a
validator to report, while the raw bytes remain what the file is written back from.
