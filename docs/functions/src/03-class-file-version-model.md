# Class File Version Model Function

## Description

`annotate4j.classfile.version` is the version metadata of the model: `ClassFileVersion`, a
record of the `major_version` and `minor_version` of a class file, and `Since`, the runtime
annotation that records the first version of the format that defined a structure of the
model. The model has one class per structure for every release and carries the "since which
version" knowledge as `@Since` on the classes; the validator compares that metadata with the
version of the file through `ClassFileVersion#defines(Class<?>)`, and the `SinceTablesTest`
of the suite pins the annotations to tables 4.4-B and 4.7-B of the JVM specification.

## Key Features

- `ClassFileVersion.of(ClassFile)` reads the two `short` items of the model as unsigned
  values (`getMajorVersion() & 0xFFFF`, `getMinorVersion() & 0xFFFF`), so the preview minor
  version 65535 becomes 65535 and not `-1`.
- The record validates both components: a value outside 0 through 65535 is not a `u2` and
  raises `IllegalArgumentException`.
- Constants for every release: `JAVA_1_4` (48.0) through `JAVA_25` (69.0), one per Java SE
  release; `PREVIEW_MINOR` is `65535`.
- `isPreview()` is `minor == PREVIEW_MINOR`; `isSupported()` is `major >= JAVA_1_4.major &&
  major <= JAVA_25.major`.
- `defines(ClassFileVersion since)` answers whether a file of this version may contain a
  structure first defined in `since`, including the preview window: a preview class file of
  major version 56 or above also defines the structures of the next two releases.
- `defines(Class<?> structureType)` reads `introducedIn(structureType)` and is `true` for a
  class without `@Since`.
- `introducedIn(Class<?>)` returns the `@Since` of the class as a `ClassFileVersion`, or
  `null` for a structure that exists since 45.3.
- `compareTo` orders by major version, then by minor version, so `58.0 < 58.65535 < 59.0`;
  `toString()` writes `major.minor`, the way the specification does.

## Related Documentation

### Technical Details
- [Version Model Design](../../design/src/02-version-model.md) - the preview window and the comparison rules
### Source Files
- src/main/java/annotate4j/classfile/version/ClassFileVersion.java - the version record, release constants and `defines` rules
- src/main/java/annotate4j/classfile/version/Since.java - the annotation that dates a structure of the model
### Related Functions
- [Version Rules](../classfile-validation/04-version-rules.md) - the validator rules `V-01` … `V-16` that use this model
- [Root Class File Structure Model](./02-class-file-structure-model.md) - `ClassFile`, whose `majorVersion` and `minorVersion` are read here

## Implementation Notes

The `@Since` annotation is `@Retention(RetentionPolicy.RUNTIME)` and `@Target(TYPE)`:

```java
public @interface Since {
    int major();
    int minor() default 0;
}
```

Only structures that appeared after 45.3 carry it; nested structures (`Requires`,
`RecordComponentInfo`, `Path` and the others) are not marked, their parent carries the
version. Examples given in the source: `@Since(major = 60)` on the `Record` attribute;
`Record` is 60.0 in the tables but present in the 58.65535 and 59.65535 class files, and
`PermittedSubclasses` is 61.0 but present in the 59.65535 and 60.65535 files.

The public API of the record:

```java
public record ClassFileVersion(int major, int minor) implements Comparable<ClassFileVersion> {
    public static final int PREVIEW_MINOR = 65535;
    public static final ClassFileVersion JAVA_1_4 = new ClassFileVersion(48, 0);
    ...
    public static final ClassFileVersion JAVA_25 = new ClassFileVersion(69, 0);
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

`defines(ClassFileVersion)` is implemented as a direct comparison plus the preview rule:

```java
if (compareTo(since) >= 0) {
    return true;
}
return isPreview() && major >= JAVA_12.major && since.major <= major + PREVIEW_WINDOW;
```

`PREVIEW_WINDOW` is the private constant `2`, derived from the preview class files of the
JDK 14, 15 and 16 compilers. Below major 56 a minor version of 65535 does not mark a preview
class file, and nothing beyond the tables is allowed.
