# Class Space and Jar Writing Function

## Description

Loads a set of class files into one **class space**: every class file of every source —
jars (multi-release or not), directories, single class files — with the classes and the
resources of the sources, so that the classes see each other by name. A space is what the
renaming mechanism of the project works on; it is also the way to write a set of class
files back to a jar entry by entry.

## Key Features

- **One space, several sources.** `ClassSpace.load(Path)` reads a source into a new space;
  `add(Path)` adds a source to a space with its classes, its resources and its directory
  entries; `addClasses(Path)` adds only the class files of a source, so that several jars
  can share a space without colliding on their manifests.
- **Sources.** A {@code .jar} or {@code .zip} file; a directory, searched recursively for
  class files, every other file a resource under its relative path; a single
  {@code .class} file. Every class file is read with the loader of the project
  ([Class File Loading and Dumping](./01-class-file-loading-and-dumping.md)).
- **A node per logical class.** `ClassSpace.node(String name)` gives the
  `ClassNode` of a class — keyed by the binary name its {@code this_class} spells — or
  {@code null}; `classes()` gives every node. A node holds its files:
  `files()` (the base file first, then the versioned files by ascending version),
  `base()` (empty for a class that exists only as versioned files),
  `version(ClassFileEntry)` and `accessFlags(ClassFileEntry)`.
- **An entry per physical file.** `ClassSpace.entries()` gives every entry of the space in
  the order of the sources and, within a source, in the order of the source. An entry
  (`StoredEntry`) knows its source (`source()`), the path it was stored under
  (`originalPath()`), its position in the source (`sourceSequence()`, `ordinal()`), its
  bytes as they were (`originalBytes()`), its time and its comment. A class file is a
  `ClassFileEntry` that also holds its model (`classFile()`), its multi-release version
  (`version()`) and its name (`binaryName()`). `entry(String path)` finds the entry a
  path was stored under.
- **A model added by hand.** `addClass(String binaryName, ClassFile)` makes a model the
  base file of the node of its class; the space keeps the very object it is given. The
  name must be the class the model declares — otherwise an
  `IllegalArgumentException`.
- **All or nothing.** A source is read and checked as a whole before anything is attached:
  when it fails, the space is exactly as it was. A class file the model cannot read is a
  `FieldReadException` whose message names the entry; a duplicate class or a colliding
  path is a `ClassSpaceException`.
- **The version stamp.** `versionStamp()` grows with every change of the space — a
  source added, a class added by hand, a model marked as changed with
  `markChanged(ClassFileEntry)`. The space owns its models: a change of a model is not
  seen by the space until it is announced.

## Related Documentation

### Technical Details
- [Class Space and Jar Writer](../design/03-class-space-and-jar-writer.md) - nodes and entries, the all-or-nothing loading
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - the loader every class file of a source is read with

### Source Files
- src/main/java/annotate4j/classfile/space/ClassSpace.java - the space: sources, nodes, entries, the version stamp
- src/main/java/annotate4j/classfile/space/ClassNode.java - one logical class or module and its files
- src/main/java/annotate4j/classfile/space/ClassFileEntry.java - a class file of a source with its model
- src/main/java/annotate4j/classfile/space/StoredEntry.java - an entry of a source as it was stored
- src/main/java/annotate4j/classfile/space/ClassSpaceException.java - a source cannot become part of a space
- src/test/java/annotate4j/classfile/space/ClassSpaceTest.java - TestNG test: a directory, a single class file, a model added by hand

### Related Functions
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - reads every class file of a source
- [Validator](./03-validator.md) - checks the model of every class file of a space

## Implementation Notes

```java
ClassSpace space = ClassSpace.load(Path.of("classes"));      // a directory, a jar or a .class file
ClassNode node = space.node("pkg/Alpha");                     // null when the space does not hold the class
ClassFileEntry base = node.base().orElseThrow();              // the file that is not multi-release
ClassFile model = base.classFile();                           // the model the space owns
StoredEntry resource = space.entry("pkg/readme.txt").orElseThrow();
```

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.space*
