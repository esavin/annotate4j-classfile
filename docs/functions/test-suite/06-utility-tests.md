# Utility Tests Function

## Description
The tests of the utilities of `annotate4j.classfile.utils`: modified UTF-8 encoding and
decoding, the descriptor grammar and the signature grammar. Three of the four classes carry
the class-level `@Test(groups = "focused")` (`DescriptorsTest`, `ModifiedUtf8EncodeTest`,
`SignaturesTest`), and the corpus-wide text walk depends on that group so that a defect
shows here before a minute of corpus loads.

## Key Features
- **Decoding modified UTF-8** (`ModifiedUtf8Test`) — one byte for `U+0001`…`U+007F`, two
  bytes for `U+0000` (as `C0 80`) and `U+0080`…`U+07FF`, three bytes for
  `U+0800`…`U+FFFF`, six bytes for a supplementary character; a malformed sequence decodes
  to `U+FFFD` instead of failing, and a zero byte decodes to the null character the way
  `java.io.DataInput.readUTF` does.
- **Encoding modified UTF-8** (`ModifiedUtf8EncodeTest`) — `ModifiedUtf8.encode` writes the
  bytes of a `CONSTANT_Utf8_info` structure, the same bytes as
  `java.io.DataOutputStream.writeUTF` without the two-byte length; 10 000 random well-formed
  strings (`STRINGS`, `SEED`) are encoded like the JDK encodes them and decode back to the
  same string; `LONGEST` is 65 535 bytes, which are accepted while 65 536 are refused.
- **Descriptors** (`DescriptorsTest`) — `Descriptors` finds the class names of a descriptor
  by the grammar of section 4.3, never by looking for the letter `L` (`Lx/La/B;` names
  `x/La/B`); a text the grammar does not read is `Optional.empty()`, never an empty list
  with the text back; the same parse drives the rewrite with a `UnaryOperator<String>`.
- **Signatures** (`SignaturesTest`) — `Signatures` reads a class type signature as one
  binary name, joining every suffix after a dot with `$` and erasing the type arguments
  (`Lpkg/Outer<TT;>.Inner;` names `pkg/Outer$Inner`); a renamed class type is printed in
  the binary form of its new name with its own type arguments, and when only an outer class
  is renamed the class type is printed as the binary form of its unchanged full name; an
  unreadable text is `Optional.empty()`.

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - the `focused` group and its ordering role
### Source Files
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8Test.java - decoding of modified UTF-8
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8EncodeTest.java - encoding of modified UTF-8
- src/test/java/annotate4j/classfile/utils/DescriptorsTest.java - the descriptor grammar
- src/test/java/annotate4j/classfile/utils/SignaturesTest.java - the signature grammar
### Related Functions
- [Specification Coverage and Corpus Texts](./02-specification-coverage-and-texts.md) - the corpus walk that depends on this group
- [Modified UTF-8](../classfile-utils/01-modified-utf8.md) - the utility under test
- [Descriptors and Signatures](../classfile-utils/02-descriptors-and-signatures.md) - the utilities under test

## Implementation Notes
`ModifiedUtf8Test` addresses `annotate4j.classfile.utils.ModifiedUtf8` by name
(`MODIFIED_UTF8`) and `ModifiedUtf8EncodeTest` compiles against `ModifiedUtf8.encode`
directly, so the decoding and encoding contracts are exercised separately. Both the
descriptor and the signature tests check the identity rewrite and a real rename, because an
identity alone would let a utility pass that returns its argument without reading it.
