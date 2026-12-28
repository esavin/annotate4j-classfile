# Descriptors and Signatures Function

## Description

Two final utility classes read the class names out of the two grammar-bearing texts of a class
file and rewrite those names: `Descriptors` for a descriptor (descriptor grammar of the JVM
specification, SE 25, section 4.3) and `Signatures` for a signature (section 4.7.9.1). Both
expose the same pair of static operations and both answer `Optional.empty()` for a text their
grammar does not read — never an empty list with the text back — so a caller cannot take a
broken text for one without classes. Neither class judges a text against the site it belongs
to; the utility reads positions and whether a text is acceptable there is for the validator to
report.

## Key Features

- `Descriptors.classNames(String descriptor)` →
  `public static Optional<List<String>> classNames(String descriptor)`: the binary names of the
  classes the descriptor names, in the order in which they appear in the text, a name repeated
  as often as it stands in it; an empty list for a descriptor without classes.
- `Descriptors.rewrite(String descriptor, UnaryOperator<String> classNames)` →
  `public static Optional<String> rewrite(String descriptor, UnaryOperator<String> classNames)`:
  the descriptor with every class name replaced by what the operator gives, or the very text
  given when no name changed.
- `Signatures.classNames(String signature)` →
  `public static Optional<List<String>> classNames(String signature)`: the binary names of the
  classes the signature names, in the order in which their class types start in the text (a
  class type before the class types of its type arguments).
- `Signatures.rewrite(String signature, UnaryOperator<String> classNames)` →
  `public static Optional<String> rewrite(String signature, UnaryOperator<String> classNames)`:
  the signature with every class type changed by what the operator makes of its names, or the
  very text given when nothing changed.
- Three forms of descriptor are read: a method descriptor `( FieldType* ) ( FieldType | V )`,
  the void descriptor `V`, and a sequence of one or more field types.
- Four forms of signature are read, taken from the first characters of the text: a method
  signature starting with `(`, or with its type parameters and then `(`; a class signature
  starting with `L`, or with its type parameters and then `L`; and a field, formal parameter,
  local variable or record component signature as one reference type signature starting with
  `L`, `T` or `[`.
- Both methods throw `NullPointerException` for a null argument; the `rewrite` methods reject
  a name that a descriptor or a signature cannot spell with
  `IllegalArgumentException`.

## Related Documentation
### Technical Details
- [Grammar Readers Design](../../design/classfile-utils/01-grammar-readers.md) - the shared
  one-pass reading model, the rename contract and the nesting of class types

### Source Files
- src/main/java/annotate4j/classfile/utils/Descriptors.java - descriptor grammar: `Reading`,
  `methodDescriptor`, `voidOrFieldTypes`, `fieldType`, `isClassName`
- src/main/java/annotate4j/classfile/utils/Signatures.java - signature grammar: the
  recursive-descent `Reading` with a node per part of the grammar

### Related Functions
- [Constant Pool and Type Helpers](./04-constant-pool-and-type-helpers.md) - the older
  text decoder that renders a descriptor into Java type names
- [Modified UTF-8 Codec](./01-modified-utf8.md) - the strings these texts are held in

## Implementation Notes

`Descriptors` reads in a single pass and builds the rewritten text as it goes: the private
`Reading` walks field types with one `position` cursor, collects a name per `L … ;` and appends
the new spelling to a `StringBuilder`. A class name inside a descriptor is a binary name:
identifiers separated by `/`, each of at least one code point and without `.`, `;` and `[`
(`isClassName`). The class names are picked by the grammar, not by scanning for the letter `L`:
`Lx/La/B;` names `x/La/B` and nothing else, whether or not another class of the set is called
`a/B`.

`Signatures` builds a node of the grammar for every part of the text with the span it occupies,
which is what lets `rewrite` reprint exactly what was written. A class type signature is read
as one binary name: every suffix after a dot is joined to it with `$` and the type arguments
are erased, the way section 4.7.9.1 maps a signature to the binary name of the class it
denotes — `Lpkg/Outer<TT;>.Inner;` names `pkg/Outer$Inner`, `Lpkg/Outer$Entry.1;` names
`pkg/Outer$Entry$1`. The operator therefore receives the full binary name of every class type
and then, for one written in the suffix form of a nested class, the binary name of every outer
class the suffixes name. An identifier of the signature grammar has at least one code point and
none of `. ; [ / < > :`.
