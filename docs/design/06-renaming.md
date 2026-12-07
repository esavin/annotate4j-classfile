# Renaming Design

## Overview

The renaming mechanism of the plan (`classfile-rename-plan.md`, a sibling of the
repository) changes a name at every place the class file format spells it: in the constant
pool entry that names the class, inside the descriptors of the fields and the methods that
have the class as their type, inside the generic signatures, in the name of a method or a
field. The mechanism is built in three layers over the model of
[One Model for Every Version](./01-one-model-for-every-version.md): the class space holds the
files and their classes ([Class Space and Jar Writer](./03-class-space-and-jar-writer.md)),
the reference linker finds every place a name is written, and the pool editor applies the
change to the constant pool.

This document starts with the texts the layers share (plan tasks 2.1–2.3): the encoding of
the strings of a class file, and the two grammars that say where a class name stands inside
a descriptor and inside a signature. The reference linker, the pool editor and the edit plan
are added here with the plan tasks that build them.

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

## Source Files

- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the modified UTF-8 of section 4.4.7, decoding and encoding
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8Test.java - TestNG test: the decoding, against the bytes the JDK writes
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8EncodeTest.java - TestNG test: the encoding, against the bytes the JDK writes, and the limit of 65 535 bytes

---

*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.utils*
