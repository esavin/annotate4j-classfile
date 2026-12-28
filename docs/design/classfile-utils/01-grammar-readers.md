# Grammar Readers Design

## Overview

`Descriptors` and `Signatures` are the two grammar-driven readers of the package. Both answer
the same two questions about a text held in a `CONSTANT_Utf8_info` structure — which class names
does it name, and what is the text with those names replaced — and both refuse a text the
grammar cannot read instead of guessing. Each class is final, has a private constructor, and
carries a private `Reading` class that does the whole job in one pass over the characters.

## Architecture / Components

### Descriptors

**File:** src/main/java/annotate4j/classfile/utils/Descriptors.java
**Purpose:** reads the descriptor grammar of the JVM specification, SE 25, section 4.3, in its
three forms: a method descriptor `( FieldType* ) ( FieldType | V )`, the void descriptor `V`
(the return descriptor of the class literal of `void.class` in an annotation), and a sequence of
one or more field types.
**API / Interface:**

```java
public static Optional<List<String>> classNames(String descriptor)

public static Optional<String> rewrite(String descriptor, UnaryOperator<String> classNames)
```

The private `Reading` collects names in a `List<String>` and the new text in a `StringBuilder`
as it advances a single `position` cursor: `read` dispatches on a leading `(`, then
`methodDescriptor`, `voidOrFieldTypes` and `fieldType`. A field type is a base type of the set
`BCDFIJSZ`, an array `[` of one, or `L ClassName ;`. `copy()` takes the current character as it
is, so the punctuation of the descriptor is reproduced without being re-derived.

### Signatures

**File:** src/main/java/annotate4j/classfile/utils/Signatures.java
**Purpose:** reads the signature grammar of section 4.7.9.1, taking the form from the first
characters of the text: a method signature starting with `(` or with its type parameters and
then `(`, a class signature starting with `L` or with its type parameters and then `L`, and a
field / formal parameter / local variable / record component signature as one reference type
signature starting with `L`, `T` or `[`.
**API / Interface:**

```java
public static Optional<List<String>> classNames(String signature)

public static Optional<String> rewrite(String signature, UnaryOperator<String> classNames)
```

Its `Reading` builds a node of the grammar for every part of the text together with the span
that part occupies, and the node reprints what was written; this is what distinguishes it from
`Descriptors`, which can reprint because the descriptor grammar has nothing to erase. A class
type signature is read as one binary name: every suffix after a dot is joined with `$` and the
type arguments are erased, as section 4.7.9.1 maps a signature to the binary name it denotes —
`Lpkg/Outer<TT;>.Inner;` names `pkg/Outer$Inner`, `Lpkg/Outer$Entry.1;` names
`pkg/Outer$Entry$1`.

## Design Decisions

- **`Optional.empty()` instead of an empty answer.** Both reader classes answer
  `Optional.empty()` for a text the grammar does not read, never an empty list with the text
  back, so that a caller cannot take a broken descriptor or signature for one without classes.
  A reading that does not consume the text to its last character is a failure.
- **Reading, not judging.** The utilities read positions. Which of the forms a site may hold is
  for the site to say, and whether a text is what the specification asks for there is for the
  validator to report; neither class knows about methods, fields or versions.
- **Class names come from the grammar, not a scan.** `Lx/La/B;` names `x/La/B` and nothing else,
  whether or not another class of the set is called `a/B`. `Descriptors` validates a name with
  `isClassName` — identifiers separated by `/`, each of at least one code point and without `.`,
  `;` and `[` — and the identifiers of the signature grammar have at least one code point and
  none of `. ; [ / < > :`.
- **The rename operator contract.** The operator receives each binary name in the order the
  names appear and gives the name to write instead; a name equal to the one received changes
  nothing, and a text in which nothing changed is given back as it is. A name that is not one
  the text can spell raises `IllegalArgumentException`, and a `null` answer raises
  `NullPointerException`.
- **Renaming in a signature suffix form.** In `Signatures` the operator additionally receives
  the binary name of every outer class a suffix names. A class type whose full name was renamed
  is printed in the binary form of its new name with its own type arguments and without those
  of its outer classes; a class type of which only an outer class was renamed keeps its full
  name (an inner class is not renamed with its outer class) but is printed in binary form, so
  the text does not name the old outer class.

## Source Files

- src/main/java/annotate4j/classfile/utils/Descriptors.java - the descriptor grammar and its
  one-pass `Reading`
- src/main/java/annotate4j/classfile/utils/Signatures.java - the signature grammar, the node
  printing and the rename rules of the suffix form


## Related Documentation

- [classfile-utils Functions](../../functions/classfile-utils.md) - what the module does from the user's side
- [classfile-utils Design Index](../classfile-utils.md) - the design index of the module
