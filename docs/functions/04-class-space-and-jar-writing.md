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
- **Sources.** A {@code .jar} or {@code .zip} file — its entries in the order of its
  central directory, directory entries and resources included; a directory, searched
  recursively for class files, every other file a resource under its relative path; a
  single {@code .class} file. Every class file is read with the loader of the project
  ([Class File Loading and Dumping](./01-class-file-loading-and-dumping.md)).
- **Multi-release jars.** A class of a multi-release jar is one node with one file per
  version: the base file and every file under {@code META-INF/versions/N/}
  (`ClassFileEntry.version()` is 0 for the base file and {@code N} for a versioned one).
  The files are analyzed as they are stored, whatever the manifest says; the versioned
  files may declare more or other members than the base file — every file is the class
  file of its own release. A class file under {@code META-INF/versions/} whose path is
  not of the strict form {@code META-INF/versions/<N>/<rest>} — {@code N} a decimal
  number of 9 or above without leading zeros, {@code <rest>} not empty — is refused with
  a {@code ClassSpaceException} naming the entry: a virtual machine would never select
  it, and writing and reading it again could change the version it belongs to. A
  resource under such a path is a resource like any other.
- **Module descriptors.** A class file with the {@code ACC_MODULE} flag is a node named by
  the real name of its module — the {@code module_name_index} of its {@code Module}
  attribute — never by {@code module-info}, the {@code this_class} of every descriptor:
  two modular jars in one space do not look like one class named twice. The node is a
  module (`ClassNode.isModule()`, `ClassFileEntry.isModule()`); a descriptor that exists
  only as a versioned file has no base file.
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
- **The order of everything.** `entries()` gives the class files, the resources and the
  directory entries of all sources in the order {@code (sourceSequence, ordinal)}: the
  sources in the order they were added, the entries of one source in the order of the
  source. A model added by hand is a source of its own with one entry.
- **All or nothing.** A source is read and checked as a whole before anything is attached:
  when it fails, the space is exactly as it was — its nodes, its entries and its stamp —
  and the next source gets the sequence number the failed one did not consume.
- **What is refused.** A `FieldReadException` whose message names the entry for a class
  file the model cannot read. A `ClassSpaceException` that names the class and both files
  for a class or a module the space already holds, in the same multi-release version; one
  that names both entries when two would be written under one path — a second manifest,
  or two module descriptors that would both be `module-info.class`; one for a class file
  that names neither its class nor its module; one for a source that is neither a jar, a
  directory nor a class file, or a file with the name of a jar that is no zip file. A
  missing source is a `NoSuchFileException`.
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
- src/test/java/annotate4j/classfile/space/ClassSpaceJarTest.java - TestNG test: jars, multi-release layouts, module descriptors, ambiguous paths, the order of several sources
- src/test/java/annotate4j/classfile/space/ClassSpaceRefusalTest.java - TestNG test: duplicates, colliding paths, nameless class files, unreadable class files, a failed source leaves the space as it was, `markChanged`
- src/test/java/annotate4j/classfile/tests/corpus/ClassSpaceCorpusTest.java - TestNG test over the artifacts: jackson-core, snakeyaml and lucene-core with their nodes and entries
- src/test/java/annotate4j/classfile/JarFixtures.java - jars for the tests, entry by entry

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

ClassSpace jar = ClassSpace.load(Path.of("app.jar"));         // multi-release: one node, a file per version
for (ClassFileEntry file : jar.node("com/x/Foo").files()) {
    System.out.println(file.version() + " " + file.originalPath());
}
```

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.space*
