# Class File Handlers Design

The design of `annotate4j.classfile.handler`: one command line round-trip tool (`ImageSweep`)
built around the public `ClassFileDescriptor` API, the `--ops` measurement of the instruction
representation (`InstructionCheck`) and the per-kind counter both reports are printed from
(`ProblemKinds`).

## Documents

- [Round-Trip Sweep Design](./classfile-handlers/01-round-trip-sweep.md) - the three components, the failure categories and the decisions behind the sweep and its check

## Function Documentation

- [Class File Handlers](../functions/classfile-handlers.md) - the function index of the module
