# Class Space and Jar Writer Design

## Overview

The class space is a layer **over** the model of
[One Model for Every Version](./01-one-model-for-every-version.md), not a change of it:
a `ClassFile` does not know that it has a path, and the space does not put references
between the models into the fields of the model. The space holds what a set of class files needs to be handled as
a set: the node of every logical class, the entries of every source with the bytes and
the metadata they were stored with, and the order of everything. The jar writer writes a
space back entry by entry from what the space holds; what a user calls is described in
[Class Space and Jar Writing](../functions/04-class-space-and-jar-writing.md).

## Architecture / Components

### The space
**File:** src/main/java/annotate4j/classfile/space/ClassSpace.java
**Purpose:** one space for the classes and the resources of several sources.
**Features:**
- The nodes by name, in the order the names first appeared in the sources; the entries of
  every source in one list, in the order of the sources.
- A source is added all or nothing: `SourceReader` reads it into a list of entries first,
  the space checks that list against itself — a class the space already holds, two
  entries that would be written under one path — and attaches it in one change only when
  everything passes.
- The version stamp grows by one with every change; the next source gets the sequence
  number `lastSequence + 1` only when it is attached.
- The space owns its models: `addClass` keeps the very object it is given, and a change
  of a model is announced with `markChanged`.

**API / Interface:**
```java
public static ClassSpace load(Path source) throws IOException, FieldReadException, ClassSpaceException
public ClassSpace add(Path source) throws IOException, FieldReadException, ClassSpaceException
public ClassSpace addClasses(Path source) throws IOException, FieldReadException, ClassSpaceException
public ClassSpace addClass(String binaryName, ClassFile file) throws ClassSpaceException
public ClassNode node(String name)
public Collection<ClassNode> classes()
public List<StoredEntry> entries()
public Optional<StoredEntry> entry(String path)
public long versionStamp()
public void markChanged(ClassFileEntry entry)
```

### The node
**File:** src/main/java/annotate4j/classfile/space/ClassNode.java
**Purpose:** one logical class or module with its physical files, keyed by the binary name
of the class — as {@code this_class} spells it, whatever the path of the file is — or, for
a module descriptor, by the real name of the module.
**Features:**
- The files by multi-release version, 0 being the base file; `files()` gives them with the
  base file first.
- `accessFlags(ClassFileEntry)` reads the flags of one physical file: the files of one
  class may differ.

### The entries
**File:** src/main/java/annotate4j/classfile/space/StoredEntry.java, src/main/java/annotate4j/classfile/space/ClassFileEntry.java
**Purpose:** what a source stored, kept as it was stored, so that it can be written back
as it was stored.
**Features:**
- `StoredEntry`: the source, the original path, the sequence number of the source and the
  ordinal in it, the original bytes, the time, the comment, the compression method.
- `ClassFileEntry`: the model, the multi-release version, the flag of a module
  descriptor, the original binary name, the flag "changed".
- `outputPath()`: the original path of an entry that keeps the name of its class — even
  when the path is not the canonical one, even when only the content changed; the
  canonical path of a class that was renamed or added by hand. A module descriptor keeps
  its original path.

### The reader of a source
**File:** src/main/java/annotate4j/classfile/space/SourceReader.java
**Purpose:** read a source into its entries without touching the space: the files of a
directory by their relative paths, a single class file. Every class file is read with the
loader of the project; a failure names the entry it comes from.

### The names
**File:** src/main/java/annotate4j/classfile/space/ClassNames.java
**Purpose:** what a model says about the class or the module it declares, answered
without throwing on a malformed model: the name of the class behind {@code this_class},
the name of the module behind the {@code Module} attribute.

## Design Decisions

- **A layer over the model.** The model is not told about paths, sources or other classes:
  core would read a `@FieldOrder` field that held another structure as part of the
  binary layout, a reference to another class does not always exist (most references
  leave the set), and one pool entry serves several roles. The space holds the graph.
- **The node is keyed by the class, not by the path.** A class file can be stored under
  any path; what defines the class is {@code this_class}. The path is kept as metadata of
  the entry and is what the entry is written under as long as the class keeps its name.
- **All or nothing.** A half-added source would be a space no analysis can trust; the
  source is read into a list first, the list is checked as a whole, and one change
  attaches it.
- **The stamp is the currency of caches.** An analysis over the space (the reference
  linker of the plan, an edit plan) remembers the stamp it was built for and refuses to
  answer for another one; every change of the space advances the stamp by exactly one.

## Source Files

- src/main/java/annotate4j/classfile/space/ClassSpace.java - the space
- src/main/java/annotate4j/classfile/space/ClassNode.java - a logical class or module
- src/main/java/annotate4j/classfile/space/StoredEntry.java - an entry of a source
- src/main/java/annotate4j/classfile/space/ClassFileEntry.java - a class file with its model
- src/main/java/annotate4j/classfile/space/ClassSpaceException.java - the space refuses a source
- src/main/java/annotate4j/classfile/space/SourceReader.java - reads a source into entries
- src/main/java/annotate4j/classfile/space/ClassNames.java - the names a model declares
- src/test/java/annotate4j/classfile/space/ClassSpaceTest.java - TestNG test: a directory, a single class file, a model added by hand

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.space*
