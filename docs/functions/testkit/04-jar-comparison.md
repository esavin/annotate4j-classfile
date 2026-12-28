# Jar Comparison Function

## Description

`JarComparison` compares two jars at the level the jar writer of the class space promises:
the names of the entries and their order, the unpacked content of every entry, the last
modified time to the second, the per-entry comment and whether an entry is a directory. It
reads both files with `ZipFile` and uses nothing of the writer, so it is an independent
oracle for the writer's promises. What the writer does not promise — the compression
method, the extra fields, the archive comment, the exact compressed bytes — is not
compared.

## Key Features

- `differences` returns the differences in the order of the entries; an empty list means
  the jars are equal at the promised level.
- A different entry count is reported first, then the entries are compared pairwise up to
  the shorter of the two lists.
- The entry names are also available on their own, in the order of the central directory.
- The last modified time is compared to the second, because the extended timestamp field
  of a zip carries no more precision.

## Related Documentation

### Technical Details
- [Fixture and Corpus Architecture Design](../../design/testkit/01-fixture-and-corpus-architecture.md) - where the comparison sits in the fixture layer

### Source Files
- testkit/src/main/java/annotate4j/classfile/JarComparison.java - the comparison

### Related Functions
- [Jar Fixtures](./03-jar-fixtures.md) - the jars the comparison is used against

## Implementation Notes

```java
public static List<String> differences(Path expected, Path actual) throws IOException
public static List<String> names(Path jar) throws IOException
```

The entry lists come from `ZipFile.entries()` in the order of the central directory. For
each pair the comparison reports a name mismatch, a directory-versus-file mismatch, a
content difference (with both sizes) or a time or comment difference; a name mismatch
skips the rest of the checks for that pair. A jar that cannot be read raises `IOException`.
