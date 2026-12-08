# Renaming Design

## Overview

The renaming mechanism of the plan (`classfile-rename-plan.md`, a sibling of the
repository) changes a name at every place the class file format spells it: in the constant
pool entry that names the class, inside the descriptors of the fields and the methods that
have the class as their type, inside the generic signatures, in the name of a method or a
field. The mechanism is built in three layers over the model of
[One Model for Every Version](./01-one-model-for-every-version.md): the class space holds the
files and their classes ([Class Space and Jar Writer](./03-class-space-and-jar-writer.md)),
the reference linker finds every place a name is written
([Reference Linker](./04-reference-linker.md)), and the pool editor applies the change to
the constant pool ([Pool Editor](./05-pool-editor.md)).

This document starts with the texts the layers share (plan tasks 2.1–2.3): the encoding of
the strings of a class file, and the two grammars that say where a class name stands inside
a descriptor and inside a signature. Both grammars are checked over the whole test corpus:
every descriptor and every signature of every corpus file is read and comes back unchanged
from the identity (`src/test/java/annotate4j/classfile/tests/corpus/TextsCorpusTest.java`).
The reference linker has a document of its own
([Reference Linker](./04-reference-linker.md)), and so has the pool editor
([Pool Editor](./05-pool-editor.md)); the edit plan and the `Renamer` are added here with
the plan tasks that build them.

## Architecture / Components

### Modified UTF-8
**File:** src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java
**Purpose:** read and write the `bytes` of a `CONSTANT_Utf8_info` structure (the JVM
specification, SE 25, section 4.4.7) — the form every name, descriptor and signature of a
class file takes.
**Features:**
- `decode` reads the bytes into a string and never fails on a malformed sequence: the
  largest unusable part of it becomes `U+FFFD`, and whether a constant is well-formed is
  for the validator to report.
- `encode` is the inverse of `decode` for every well-formed string: it writes the same
  bytes as `java.io.DataOutputStream.writeUTF`, without the two-byte length. `U+0000`
  becomes `C0 80`, a character above `U+FFFF` the six bytes of its two surrogate code units.
- `encode` refuses a string that needs more than 65 535 bytes with an
  `IllegalArgumentException`: the `length` of the structure is a `u2`, and a new constant
  the pool editor writes must fit it.

**API / Interface:**
```java
public static String decode(byte[] bytes)
public static byte[] encode(String text)
```

### Descriptors
**File:** src/main/java/annotate4j/classfile/utils/Descriptors.java
**Purpose:** find the class names inside a descriptor — the text of a `CONSTANT_Utf8_info`
structure that the `descriptor_index` of a field, a method, a record component, a
`CONSTANT_NameAndType_info` or a `CONSTANT_MethodType_info` points at, the one of a local
variable table row, the `type_index` of an annotation, or the return descriptor of the class
literal of an annotation — and give the descriptor back with other names.
**Features:**
- The names are found by position, by the grammar of the JVM specification, SE 25, section
  4.3: a class type is what stands between `L` and `;` behind as many `[` as the array has
  dimensions, in a parameter list, as a return type. `Lx/La/B;` names `x/La/B` and nothing
  else, whether or not a class `a/B` exists.
- A text is read in one of three forms: a method descriptor
  `( FieldType* ) ( FieldType | V )`; the void descriptor `V`; or a sequence of one or more
  field types — a field descriptor and a return descriptor are such a sequence of one type.
- A binary name follows sections 4.2.1 and 4.2.2: identifiers separated by `/`, each of at
  least one code point and without `.`, `;` and `[`. Anything else — `L` without `;`, an
  unknown character, no return descriptor, `V` where a field type stands — is not read.
- A text that is not read is `Optional.empty()` from both methods, never an empty list with
  the text back: a caller cannot take a broken descriptor for a descriptor without classes,
  and turns it into a diagnostic (`E-UNPARSABLE-TEXT` in the plan).
- `rewrite` gives the very text back when no name changed. The operator receives the binary
  names in their order and must give back names a descriptor can spell: `null` is a
  `NullPointerException`, an unspellable name an `IllegalArgumentException`.
- The utility reads positions and does not judge a text: which form a site may hold is for
  the site to say, and whether a text is what the specification asks for is for the validator
  to report.

**API / Interface:**
```java
public static Optional<List<String>> classNames(String descriptor)
public static Optional<String> rewrite(String descriptor, UnaryOperator<String> classNames)
```

### Signatures
**File:** src/main/java/annotate4j/classfile/utils/Signatures.java
**Purpose:** find the class names inside a signature — the text of a `CONSTANT_Utf8_info`
structure that the `signature_index` of a `Signature` attribute, on a class, a field, a
method or a record component, or of a local variable type table row points at — and rewrite
the signature with other names.
**Features:**
- The text is read by a recursive descent over the grammar of the JVM specification, SE 25,
  section 4.7.9.1. The first characters say which signature it is: a method signature starts
  with `(` or with its type parameters, a class signature with `L` or with its type
  parameters, and the signature of a field, of a local variable or of a record component is
  one reference type signature.
- A class type signature is read as one binary name, the way the section maps it to the
  class it denotes: every suffix after a dot is joined with `$`, the type arguments are
  erased. `Lpkg/Outer<TT;>.Inner;` names `pkg/Outer$Inner` and `Lpkg/Outer$Entry.1;` names
  `pkg/Outer$Entry$1`; a type variable names nothing.
- The names are given in the order in which the class types start in the text: a class type
  before the class types of its type arguments.
- A class type that is renamed is printed in the binary form of its new name with its own
  type arguments, without the ones of its outer classes: `Lpkg/Outer<Lo/x/D;>.Inner<Le/y/F;>;`
  with `pkg/Outer$Inner` renamed to `b/In` becomes `Lb/In<Le/y/F;>;`.
- A class type of which only an outer class was renamed keeps its name and is printed in the
  binary form of that name: `Lpkg/Outer<TT;>.Inner;` with `pkg/Outer` renamed becomes
  `Lpkg/Outer$Inner;`.
- A class type that keeps its name and its outer classes stays as it was written; only the
  class types inside its type arguments are rewritten in place.
- The operator receives the full binary name of a class type and then the binary name of
  every outer class its suffix form names; it must give back names a signature can spell:
  identifiers without `. ; [ < > :`.
- An identifier of the grammar has at least one code point and none of `. ; [ / < > :`. A
  text the grammar does not read is `Optional.empty()` from both methods — a type argument
  list without an argument, a class signature without its superclass, a method signature
  without its result, an array in a throws clause.

**API / Interface:**
```java
public static Optional<List<String>> classNames(String signature)
public static Optional<String> rewrite(String signature, UnaryOperator<String> classNames)
```

## Design Decisions

- **The JDK is the oracle of the encoding.** `DataOutputStream.writeUTF` writes exactly the
  format of section 4.4.7, and the test compares the encoder with it on thousands of random
  strings rather than with byte arrays written by hand.
- **An isolated surrogate is encoded, not refused.** A string that is not well-formed UTF-16
  — one surrogate code unit without its pair — is written as three bytes, as `writeUTF`
  writes it. The decoder makes `U+FFFD` of such bytes on purpose, so `decode(encode(s))` is
  `s` for a well-formed string only; the class file format defines no meaning for a lone
  surrogate.
- **The limit is checked before a byte is written.** One pass counts the bytes and refuses
  the string over the limit; the second fills an array of exactly that size.
- **The letter `L` is not a marker.** The audit of the renaming plan (its section 3.2,
  observation 2) tried to find class types by the characters allowed before an `L` and missed
  three kinds of them: a type after a primitive (`ZL…;`), a type after the formal type
  parameters of a signature (`>L…;`), and the suffix form of a nested class. Only the
  position in the grammar was exact. `Descriptors` and `Signatures` therefore read the text
  from its first character and never search.
- **A text that is not read is empty, not unchanged.** The result is an `Optional`, so a
  caller that has a broken descriptor or signature cannot take it for one without classes;
  the plan turns the empty result into `E-UNPARSABLE-TEXT` for a text a rewrite needs, and
  into `W-UNPARSABLE-TEXT` for a text it only inspects.
- **The older type utilities are not reused.** `TypeDecoder` and `TypeListIterator` print
  types for the `toString()` methods of the model; they are heuristics without a position in
  the grammar and without a diagnostic, and a utility of the renaming must say exactly what
  it read and where.
- **A nested class is renamed only when it is named.** The binary name of an inner class
  contains the name of its outer class, and they are two classes: renaming `pkg/Outer` leaves
  `pkg/Outer$Inner` what it is. A signature written in the suffix form names the outer class
  on its own, with type arguments — so when the outer class is renamed, the class type is
  rewritten to the binary form of the inner class, otherwise the text would go on naming
  a class that no longer has that name.
- **The binary form carries only the own type arguments.** A class type printed as
  `L<binary name><own arguments>;` has no place for the type arguments of its outer classes;
  they are dropped. The result is a rawer signature of the same class — valid, with less
  information — where keeping the suffix form would keep the old name.

## Source Files

- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the modified UTF-8 of section 4.4.7, decoding and encoding
- src/main/java/annotate4j/classfile/utils/Descriptors.java - the class names inside a descriptor, by the grammar of section 4.3
- src/main/java/annotate4j/classfile/utils/Signatures.java - the class names inside a signature, by the grammar of section 4.7.9.1
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8Test.java - TestNG test: the decoding, against the bytes the JDK writes
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8EncodeTest.java - TestNG test: the encoding, against the bytes the JDK writes, and the limit of 65 535 bytes
- src/test/java/annotate4j/classfile/utils/DescriptorsTest.java - TestNG test: the forms of a descriptor, the names in their order, the texts that are not read
- src/test/java/annotate4j/classfile/utils/SignaturesTest.java - TestNG test: the three signatures of the grammar, the binary name of a nested class, the binary form of a renamed class type, the texts that are not read
- src/test/java/annotate4j/classfile/tests/corpus/ClassFileTexts.java - a direct walk of a loaded model that reports every descriptor site and every signature site
- src/test/java/annotate4j/classfile/tests/corpus/TextsCorpusTest.java - TestNG test over the corpus: every descriptor and every signature read, and rewritten to itself

---

*Last updated: 2026-12-08*
*Areas: annotate4j.classfile.utils*
