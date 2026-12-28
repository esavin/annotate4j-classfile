# Version Model Design

## Overview

The model has one class per structure of every class file version, and the knowledge "since
which version this structure exists" is metadata: the `@Since` annotation on the structure
classes, checked against the tables of the JVM specification by a test. `ClassFileVersion`
is the other half of that pair: the version of one class file, with the operations the
validator and the tests ask of it — is it a preview file, is it in the supported range, does
it define a structure. A version never forks the model; it only changes which structures a
file may contain.

## Architecture / Components

### ClassFileVersion — the version of a file

**File:** `src/main/java/annotate4j/classfile/version/ClassFileVersion.java`
**Purpose:** a record of the `major_version` and `minor_version` items of JVMS §4.1, with
the release constants `JAVA_1_4` (48.0) through `JAVA_25` (69.0) and the queries the model
answers about a version.
**API / Interface:**

```java
public record ClassFileVersion(int major, int minor) implements Comparable<ClassFileVersion> {
    public static final int PREVIEW_MINOR = 65535;
    public static ClassFileVersion of(ClassFile classFile)
    public boolean isPreview()
    public boolean isSupported()
    public boolean defines(ClassFileVersion since)
    public static ClassFileVersion introducedIn(Class<?> structureType)
    public boolean defines(Class<?> structureType)
    public int compareTo(ClassFileVersion other)
    public String toString()
}
```

`of(ClassFile)` masks both `short` items of the model with `0xFFFF`, so the preview minor
version 65535 is read as 65535 rather than `-1`. The compact constructor validates both
components as `u2` values (0 through 65535) and throws `IllegalArgumentException` otherwise.
`isSupported()` is a major-version range check (`JAVA_1_4.major` to `JAVA_25.major`), so the
preview files of those releases belong to the range. `compareTo` orders by major version and
then by minor version, which places a preview file after the final format of its release
(`58.0 < 58.65535 < 59.0`); `toString()` writes `major.minor`.

### Since — the first version of a structure

**File:** `src/main/java/annotate4j/classfile/version/Since.java`
**Purpose:** marks a structure class with the version of the format that first defined it,
as the tables of the specification give it (table 4.4-B for constants, table 4.7-B for
attributes).
**API / Interface:**

```java
@Retention(RetentionPolicy.RUNTIME)
@Target(TYPE)
public @interface Since {
    int major();
    int minor() default 0;
}
```

`ClassFileVersion.introducedIn(Class<?>)` reads it as a `ClassFileVersion`, or `null` when a
class carries none — everything that exists since 45.3, which is defined in every version.
`ClassFileVersion.defines(Class<?>)` is `true` for such a class and `defines(since)` for a
marked one; that is the single comparison the validator makes between a structure and the
version of the file.

### The preview window

**File:** `src/main/java/annotate4j/classfile/version/ClassFileVersion.java`
**Purpose:** the rule for preview class files, whose structures are not all in the tables of
the specification.
**API / Interface:**

```java
private static final int PREVIEW_WINDOW = 2;

public boolean defines(ClassFileVersion since) {
    if (compareTo(since) >= 0) {
        return true;
    }
    return isPreview() && major >= JAVA_12.major && since.major <= major + PREVIEW_WINDOW;
}
```

## Design Decisions

- **Metadata, not subclasses.** Every structure has one class for all versions; `@Since` is
  the only version marker, and `SinceTablesTest` pins its placement to the tables of the
  specification rather than trusting a hand-maintained list in the model.
- **Nested structures carry no `@Since`.** `Requires`, `RecordComponentInfo`, `Path` and the
  others never occur without their parent, whose version is theirs.
- **A preview file is a minor version item.** `isPreview()` is `minor == PREVIEW_MINOR`;
  from major version 56 on the specification allows minor version 0 or 65535, and a preview
  class file depends on the preview features of its release.
- **The preview window reaches two releases ahead.** The preview class files of the JDK 14,
  15 and 16 compilers show how far that reaches: `Record` is 60.0 in the tables and present
  in 58.65535 and 59.65535, `PermittedSubclasses` is 61.0 and present in 59.65535 and
  60.65535. A preview class file of major version `M` (minor 65535, major 56 or above)
  therefore defines every structure of the releases up to `M + 2`; below major 56 a minor
  version of 65535 does not mark a preview class file and nothing is allowed beyond the
  tables.
- **Unsigned values at the boundary.** The model keeps `u2` items in `short`; `of(ClassFile)`
  converts them once, and the rest of the version logic works on ints in 0 through 65535.

## Source Files

- src/main/java/annotate4j/classfile/version/ClassFileVersion.java - the version record, release constants, `defines` and the preview window
- src/main/java/annotate4j/classfile/version/Since.java - the annotation on the dated structure classes

## Related Documentation

- [src Functions](../../functions/src.md) - what the module does from the user's side
- [src Design Index](../src.md) - the design index of the module
