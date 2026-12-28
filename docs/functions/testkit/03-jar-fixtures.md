# Jar Fixtures Function

## Description

`JarFixtures` builds jars for tests entry by entry: the order of the entries, directory
entries, the compression method, the time, the per-entry comment and the extra field, plus
an archive comment. A manifest is given as its raw text, the class files of a directory
compiled by `ClassFileFixtures` become entries, and a multi-release layout is assembled
from class files compiled from different sources per version. The class also wraps
`keytool` and `jarsigner` of the running JDK to sign a jar and to report what
`jarsigner -verify` says about it.

## Key Features

- A fluent jar description: `jar()` → `add` / `addAll` / `archiveComment` → `bytes()`,
  `write(Path)` or `writeTo(Path)`.
- Deterministic output: an entry without an explicit time gets `DEFAULT_TIME`, a whole
  second, so that two jars built from one description are equal.
- Entries that the JDK's `ZipOutputStream` refuses or does not produce on its own: a
  stored directory entry, an entry with a comment or an extra field, and a zip that names
  one path twice (`zipWithOneNameTwice`).
- Manifests written the way the `jar` tool writes them, with an empty line ending the main
  section.
- Signing and real verification through the tools of the running JDK; a runtime that lacks
  them signs nothing (`sign` returns `false`) and reports `null` for the verification.

## Related Documentation

### Technical Details
- [Fixture and Corpus Architecture Design](../../design/testkit/01-fixture-and-corpus-architecture.md) - the fixture layer as a whole

### Source Files
- testkit/src/main/java/annotate4j/classfile/JarFixtures.java - entries, jars, extras, signing

### Related Functions
- [Jar Comparison](./04-jar-comparison.md) - independent comparison of two jars at the level the writer promises
- [Class File Fixtures](./01-class-file-fixtures.md) - the compiled class files that become jar entries

## Implementation Notes

Building blocks:

```java
public static final FileTime DEFAULT_TIME = FileTime.from(Instant.parse("2024-05-06T07:08:10Z"));
public static Entry file(String path, byte[] content)
public static Entry directory(String path)
public static Jar jar()
public static byte[] manifest(String... attributes)
public static byte[] unixExtra(int uid, int gid)
public static byte[] customExtra(int id, byte[] data)
public static List<Entry> classFiles(Path classes) throws IOException
public static List<Entry> versionedClassFiles(Path classes, int version) throws IOException
public static byte[] zipWithOneNameTwice(String path, byte[] first, byte[] second) throws IOException
```

`file` is deflated by default and `directory` is stored by default (the way most archivers
write it; `Entry.deflated()` gives the way the jars of snakeyaml and jackson-core are
written). `Entry` offers `stored()`, `deflated()`, `time(FileTime)`, `comment(String)` and
`extra(byte[])`; `Jar` offers `add(Entry)`, `addAll(List<Entry>)`,
`archiveComment(String)`, `paths()`, `bytes()`, `write(Path)` and `writeTo(Path)`.

Extra fields: `customExtra` rejects the id `0x0001` (ZIP64) and `0x5455` (the extended
timestamps the JDK writes itself) and a data array longer than `0xFFFF`;
`unixExtra(int uid, int gid)` builds the Info-Zip Unix field (id `0x7875`) out of it.
`manifest` rejects an attribute that is not a short `Name: value` line and writes every
line with CRLF, ending the main section with an empty line.

`classFiles` walks a directory of classes and returns the `.class` files as deflated
entries in the order of their relative paths; `versionedClassFiles` prefixes the same
entries with `META-INF/versions/<version>/` and rejects a version below 9.
`zipWithOneNameTwice` writes the two entries stored, with no time and no extra field, both
in the local headers and in the central directory.

Signing:

```java
public static synchronized boolean sign(Path jar) throws IOException
public static String verification(Path jar) throws IOException
```

`sign` runs `keytool` once to create a PKCS12 keystore with a self-signed RSA key pair
(`-keysize 2048`, `-validity 2`) in a temporary directory and then runs `jarsigner` on the
jar in place; both tools are taken from the `bin` of `java.home`. `verification` returns
what `jarsigner -verify` printed, or `null` when the running JDK has no `jarsigner`. A
tool that exits non-zero raises an `IOException` carrying its output.
