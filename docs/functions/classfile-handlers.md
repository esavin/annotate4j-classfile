# Class File Handlers

The `annotate4j.classfile.handler` package holds the command line round-trip tool of the
library. `ImageSweep` reads every class file of a source — the runtime image of the running JDK
(`jrt:/`), one module of it, a directory searched recursively, a single `.class` file, or a
`.jar` / `.zip` archive — reads each one with `ClassFileDescriptor`, writes it back and compares
the written bytes with the bytes read, never stopping at the first class file that fails. With
`--ops` it additionally checks the instruction representation of every `Code` attribute through
`InstructionCheck`, whose counts and examples are printed by the package-private `ProblemKinds`
aggregator together with the classified round-trip failures.

## Documents

- [Round-Trip Sweep](./classfile-handlers/01-image-sweep.md) - the `ImageSweep` command line tool: sources, `--ops`, `--save-failures`, the summary and the exit codes
- [Instruction Representation Check](./classfile-handlers/02-instruction-representation-check.md) - the `--ops` check of every `Code` attribute: null operation lists, `toString()` failures and count mismatches against the walker
- [Problem Kinds and Failure Reports](./classfile-handlers/03-problem-kinds-and-reports.md) - `ProblemKinds` counting and printing, and the failure classification and byte-difference helpers of `ImageSweep`

## Design

- [Round-Trip Sweep Design](../design/classfile-handlers/01-round-trip-sweep.md) - how the sweep, the check and the counting aggregate fit together
- [Design index](../design/classfile-handlers.md)
