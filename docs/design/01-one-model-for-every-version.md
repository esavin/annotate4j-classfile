# One Model for Every Version Design

## Overview

One model-superset serves every class file version: every structure that any version
from 48.0 (Java 1.4) through 69.0 (Java 25) and their preview releases defines is one set
of classes, so a version never forks the model. The knowledge "since which version a
structure exists" is metadata — the `@Since` annotation on the class, checked against
the tables of the JVM specification by a test — and the rules of the specification are a
separate pass: the loader stays lenient and reads what it can, the validator
(`annotate4j.classfile.validation`) reports what the specification forbids. Three parts
carry the design: the model-superset, the `@Since` metadata with `ClassFileVersion`, and
the split between a lenient loader and a strict validator.

## Architecture / Components

### The model-superset
**File:** src/main/java/annotate4j/classfile/structure/ClassFile.java, src/main/java/annotate4j/classfile/structure/attribute/Attribute.java, src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolItem.java
**Purpose:** one class per structure of chapter 4 of the specification, whichever version
introduced it. The layout of every structure is declared on its fields with the
annotations of annotate4j-core, and the generic loader of core reads and writes the
model by them; there is no code per version anywhere.
**Features:**
- `ClassFile` declares the sixteen ordered items of the `ClassFile` structure; the
  items that appeared after 45.3 — the constant pool entries, the attributes — live in
  the pool list and in the attribute lists, not in the root.
- A field without `@FieldOrder` takes no part in reading and writing — for example the
  `operationList` of `CodeAttribute`, a derived representation.
- Every `u2` of the file is stored in a `short` and read as the unsigned value it is;
  whoever addresses the constant pool masks the index (`index & 0xFFFF`).
- A structure is read into its class through the inheritor selection of core: an
  attribute by its name (`Attribute.getInheritor()`), a constant by its tag
  (`ConstantPoolItem.getInheritor()`), an instruction by its opcode
  (`Operation.getInheritor()`).

**API / Interface:**
```java
public Class<? extends Attribute> getInheritor() throws InheritorNotFoundException
public Collection<Class<? extends Attribute>> getInheritors()
```
```java
public Class<? extends ConstantPoolItem> getInheritor() throws InheritorNotFoundException
public Collection<Class<? extends ConstantPoolItem>> getInheritors()
protected ConstantPoolItem getConstantPoolEntry(short index)
```

### The `@Since` metadata and `ClassFileVersion`
**File:** src/main/java/annotate4j/classfile/version/Since.java, src/main/java/annotate4j/classfile/version/ClassFileVersion.java
**Purpose:** say since which version of the class file format a structure exists, and
answer for a file what that version defines. `@Since` sits on every class of the model
that appeared after 45.3 — a constant by its tag (table 4.4-B), an attribute by its
name (table 4.7-B), an instruction — and on nothing that exists since 45.3; a nested
structure (`Requires`, `RecordComponentInfo`, `Path`) carries none: it never occurs
without its parent, whose version is its own. `ClassFileVersion` is a version
`major.minor` with the one comparison the validator makes between a structure and the
version of the file.
**Features:**
- `of(ClassFile)` reads both items as the unsigned `u2` they are — the minor version
  65535 of a preview class file is the negative `-1` as a `short`.
- `isSupported()` is true from 48.0 through 69.0 and for the preview class files of
  these releases; a file below is read without guarantee, a file above is newer than the
  specification the model is built from.
- `defines(ClassFileVersion)`: a structure first defined in `since` is defined in a file
  whose version is at least `since` — and in a preview class file of a release when the
  structure becomes final in one of the next two releases: the preview class files of
  the JDK 14, 15 and 16 compilers show that a preview feature appears up to two releases
  before it is final (`Record` is 60.0 in the tables and present in 58.65535,
  `PermittedSubclasses` is 61.0 and present in 59.65535).
- The order of the versions is by major, then by minor: `58.0 < 58.65535 < 59.0`.

**API / Interface:**
```java
@Retention(RetentionPolicy.RUNTIME)
@Target(TYPE)
public @interface Since {

    /**
     * The major version that first defined the structure.
     *
     * @return the {@code major_version} of that version
     */
    int major();

    /**
     * The minor version that first defined the structure.
     *
     * @return the {@code minor_version} of that version
     */
    int minor() default 0;
}
```
```java
public record ClassFileVersion(int major, int minor) implements Comparable<ClassFileVersion>
public static ClassFileVersion of(ClassFile classFile)
public boolean isPreview()
public boolean isSupported()
public boolean defines(ClassFileVersion since)
public static ClassFileVersion introducedIn(Class<?> structureType)
public boolean defines(Class<?> structureType)
```

### The lenient loader
**File:** src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java, src/main/java/annotate4j/classfile/structure/attribute/UnknownAttribute.java, src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java, src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java
**Purpose:** read every file of every version, and refuse only what the model cannot
represent. What the specification forbids is left to the validator.
**Features:**
- An attribute the specification does not define is read into `UnknownAttribute`, its
  bytes kept verbatim and written back unchanged (section 4.7.1: a virtual machine must
  ignore what it does not recognize).
- A `code[]` array the instruction layer cannot decode costs the derived instruction
  list, not the file: `CodeAttribute.getOperationList()` is `null`,
  `CodeAttribute.getOperationListError()` says at which offset, and the raw bytes are
  written back.
- A malformed `CONSTANT_Utf8_info` decodes with `U+FFFD` in place of the unusable part;
  the raw bytes are what the file is written back from.
- What the loader refuses, with a managed `FieldReadException`: a stream that ends
  inside a structure, a constant pool tag the model does not know, and an attribute
  whose fields do not consume exactly `attribute_length` bytes.

### The separate validator
**File:** src/main/java/annotate4j/classfile/validation/RuleBasedClassFileValidator.java
**Purpose:** the rules of the specification as a pass of its own, over the model as it
was read: what the version rules of chapter 4 forbid (a constant, an attribute or an
instruction in a file older than its definition, an unassigned flag, a minor version
that is neither 0 nor a preview) and what the shape of a structure forbids. Described in
[Validator](../functions/03-validator.md); the validator never changes the model and
never throws on a malformed one.

## Design Decisions

- **One model-superset, not a model per version.** A version never forks the classes:
  a class file of 69.0 and one of 48.0 are read into the same `ClassFile` graph, and the
  code that uses the model never dispatches on the version to find a field.
- **Metadata over code.** "Since which version a structure exists" is an annotation, not
  a conditional. `SinceTablesTest` pins the placement of every `@Since` to the tables of
  the specification, so a wrong date is a failing test.
- **A lenient loader and a strict validator.** The loader reads what it can and keeps
  the bytes it cannot interpret; the validator reports what the specification forbids,
  with the address of the finding. A tool that rewrites class files — the sweep of the
  JDK image, for example — can read a file the specification rejects and still write it
  back unchanged.
- **The preview window is two releases.** A preview class file of major version `M`
  (minor 65535, `M >= 56`) defines every structure of the releases up to `M + 2`; the
  number comes from the preview class files the JDK 14–16 compilers wrote and is
  verified by `ClassFileVersionTest`.
- **The supported range is 48.0 through 69.0.** Files below 48.0 are read without
  guarantee: they are not covered by the tests; the validator reports such a file as a
  warning (rule V-01), not as an error.
- **The instruction layer is derived.** Instructions are decoded after the `code[]`
  bytes are read, by a loader of their own, and are never written: writing stays
  byte-exact whatever the instruction layer makes of the bytes.

## Source Files

### The model
- src/main/java/annotate4j/classfile/structure/ClassFile.java - the root of the model
- src/main/java/annotate4j/classfile/structure/attribute/Attribute.java - the base of the attributes and the selection by name
- src/main/java/annotate4j/classfile/structure/attribute/UnknownAttribute.java - an attribute the specification does not define
- src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java - the `Code` attribute; the derived instruction list and its error
- src/main/java/annotate4j/classfile/structure/constantpool/ConstantPoolItem.java - the base of the pool entries and the selection by tag
- src/main/java/annotate4j/classfile/structure/operation/Operation.java - the base of the instructions and the selection by opcode
- src/main/java/annotate4j/classfile/structure/ - the model, one class per structure

### The version metadata
- src/main/java/annotate4j/classfile/version/Since.java - the version that first defined a structure
- src/main/java/annotate4j/classfile/version/ClassFileVersion.java - a version and what it defines

### Reading and writing
- src/main/java/annotate4j/classfile/loader/EntrySizeSupportLoader.java - the lenient loader
- src/main/java/annotate4j/classfile/dump/EntrySizeDumpBuilder.java - the byte-exact dumper
- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the decoding of modified UTF-8

### The validator
- src/main/java/annotate4j/classfile/validation/RuleBasedClassFileValidator.java - the validator
- src/main/java/annotate4j/classfile/validation/rule/ - the 22 rules

### The tests that pin the design
- src/test/java/annotate4j/classfile/version/SinceTablesTest.java - TestNG test: the `@Since` of every class against the tables of the specification
- src/test/java/annotate4j/classfile/version/ClassFileVersionTest.java - TestNG test: what a version defines, the preview window, the order
- src/test/java/annotate4j/classfile/tests/corpus/CorpusVersionsTest.java - TestNG test: every version from 48.0 to 69.0 and 69.65535 occurs in the corpus
- src/test/java/annotate4j/classfile/tests/corpus/SpecCoverageTest.java - TestNG test: every construction of chapter 4 occurs in the corpus
- src/test/java/annotate4j/classfile/tests/corpus/RoundTripTest.java - TestNG test: every corpus file round-trips byte for byte
- src/test/java/annotate4j/classfile/tests/corpus/CorpusValidationTest.java - TestNG test: the validator reports nothing on the corpus
- src/test/java/annotate4j/classfile/tests/corpus/CorruptionResilienceTest.java - TestNG test: a corrupted file fails with a managed exception, never an accident of an unchecked index
- src/test/java/annotate4j/classfile/tests/UnknownAttributeTest.java - TestNG test: an undefined attribute is read and written back unchanged
- src/test/java/annotate4j/classfile/tests/CodeAttributeErrorTest.java - TestNG test: an undecodable `code[]` keeps the file intact
- src/test/java/annotate4j/classfile/tests/Utf8DecodingTest.java - TestNG test: modified UTF-8 decodes as the specification defines it

### The corpus the tests run on
- [Test Corpus](./02-test-corpus.md) - the sources of the corpus and the oracles

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.structure, annotate4j.classfile.version, annotate4j.classfile.loader, annotate4j.classfile.validation*
