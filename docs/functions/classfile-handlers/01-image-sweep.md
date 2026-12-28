# Round-Trip Sweep Function

## Description

`ImageSweep` is the command line acceptance run of the library: it reads every class file of a
source with `ClassFileDescriptor`, writes the model back to bytes with the dump builder of the
same descriptor, and compares the two byte arrays. A class file that cannot be read, cannot be
written, or is written differently never stops the sweep — the failure is caught, classified
and counted, and the sweep goes on to the next class file.

The source is given on the command line:

- `jrt:/` — the whole image of the running JDK;
- `jrt:/<module>` — one module of it;
- a directory — searched recursively for `*.class`;
- a `.class` file, a `.jar` or a `.zip` file.

## Key Features

- Entry point `public static void main(String[] args)`, which calls
  `new ImageSweep().run(args, System.out)` and ends with `System.exit(exitCode)`. An
  `IllegalArgumentException` or an `IOException` prints `ImageSweep: <message>` on
  `System.err` (the usage text as well, for the argument case) and exits with 2.
- `public int run(String[] args, PrintStream out) throws IOException` — parses the command line,
  sweeps the source named by the single operand and prints the summary on `out`. It returns the
  exit code: `0` when everything is fine, `1` when there are failures.
- Options: `--ops` also runs the instruction representation check
  (`InstructionCheck`) on every class file that was read; `--save-failures <zip>` writes the
  bytes of the class files that failed the round trip into the named zip file. Any other
  argument starting with `--` raises `IllegalArgumentException("unknown option ...")`; a missing
  or repeated operand raises `no <source> given` or `exactly one <source> is allowed`.
- One class file is swept by `descriptor.getLoader(new ByteArrayInputStream(bytes)).load()`
  followed by `descriptor.getDumpBuilder(buffer).dump(structure)`, and the result is compared
  with `Arrays.equals(written, bytes)`. A structure the loader returns that is not a `ClassFile`
  is a read error (`the loader returned a <class>`).
- Failures are classified into four categories whose names start the "failures by kind" section:
  `read errors`, `write errors`, `written with differences`, `unreadable sources`.
- A version histogram is printed for the class files met, keyed by `major_version` and
  `minor_version` (bytes 4 to 7): one line `major.minor: <class files> [<written without
  differences>]`, with the key `-1` printed as `not a class file`.
- The summary ends with `RESULT: OK` or `RESULT: FAILURES=<n>`, where `<n>` counts the
  round-trip failures plus — with `--ops` — the `Code` attributes with instruction problems and
  the class files the check could not examine.
- The sweep is single threaded.

## Related Documentation

### Technical Details
- [Round-Trip Sweep Design](../../design/classfile-handlers/01-round-trip-sweep.md) - design overview

### Source Files
- src/main/java/annotate4j/classfile/handler/ImageSweep.java - the command line tool, the
  sources, the round trip, the failure classification and the summary
- src/main/java/annotate4j/classfile/ClassFileDescriptor.java - the descriptor whose loader and
  dump builder the sweep uses

### Related Functions
- [Instruction Representation Check](./02-instruction-representation-check.md) - what `--ops` adds to the sweep
- [Problem Kinds and Failure Reports](./03-problem-kinds-and-reports.md) - the counting and printing behind the summary

## Implementation Notes

`--ops` is read before the sweep and builds the `InstructionCheck` once; `--save-failures` opens
a `ZipOutputStream` in a try-with-resources around the sweep and the failed class files are
added with `putNextEntry(new ZipEntry(entryName))` — the entry name is the path relative to the
base directory for a directory sweep, the archive entry name for an archive, and the file name
for a single file. Only failures that carry bytes are saved, so an `unreadable sources` failure
is never in the zip.

The directory walk uses `Files.walkFileTree` with a `SimpleFileVisitor`; an `IOException` from
`Files.readAllBytes` or from an archive entry becomes an `unreadable sources` failure instead of
ending the sweep. Only `OutOfMemoryError` is rethrown by the per-file read and write steps; every
other `Throwable` becomes a failure.
