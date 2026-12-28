# Handler Tooling and Documentation Guard Tests Function

## Description
End-to-end tests of the command line handlers of the project plus the guard that keeps the
project documentation honest. `ImageSweepTest` drives `ImageSweep` over class files it
compiles at run time, `InstructionCheckTest` drives the instruction representation check on
class files built in memory, `ProblemKindsTest` covers the problem report of the handlers,
and `DocumentationTest` checks the documentation tree and the code examples it contains
against the current API.

## Key Features
- **Image sweep** (`ImageSweepTest`) — a directory, a jar and a single file must find the
  same class files; a sound class file passes; a broken one is classified as a read error,
  saved with `--save-failures` and turns the exit code to 1; `--ops` counts every `Code`
  attribute; a module of the runtime image is swept; a bad command line is rejected.
- **Instruction representation check** (`InstructionCheckTest`) — on class files built in
  memory, where every `Code` attribute says what the operation list of the model is, the
  check finds the attributes wherever they sit and counts each defect once: a null list, an
  exception of `toString()`, a count that differs from the walker, and an array the walker
  cannot decode (`UNDEFINED_OPCODE` is `0xCB` followed by a return).
- **Problem report** (`ProblemKindsTest`) — problems are counted per kind, each kind keeps
  three examples, and the printout lists the most frequent kind first; `kinds.total()` is
  the sum, `kinds.isEmpty()` tells whether anything was reported, and the kinds beyond the
  fortieth are summed up in one line instead of being listed.
- **Hand-made class files** (`MinimalClassFile`) — a package-private helper that builds a
  class file byte by byte: class `Test`, version `52.0`, one static method `m()V` whose
  `code[]` is given (`MinimalClassFile.withCode(byte[])`), so the handler tests control the
  exact instruction bytes.
- **Documentation guard** (`DocumentationTest`) — the documentation root holds exactly the
  declared entries (`DOCS_ROOT_ENTRIES`); documents of `functions/` and `design/` are named
  `01-….md` style (`DOC_NAME`) with unique numbers; every relative link resolves; every
  cited `src/...` path exists in the tree; every document is linked from the hub; every
  `id()` of the rules of `RuleBasedClassFileValidator` appears in the validator document
  with the same level and the same specification paragraphs; and every fenced `java` block
  declaring a `public class` compiles against the current API and runs its `main`.

## Related Documentation
### Technical Details
- [Test Suite Architecture Design](../../design/test-suite/01-test-suite-architecture.md) - the layout of the suite and the documentation guard
### Source Files
- src/test/java/annotate4j/classfile/handler/ImageSweepTest.java - the image sweep end to end
- src/test/java/annotate4j/classfile/handler/InstructionCheckTest.java - the instruction representation check
- src/test/java/annotate4j/classfile/handler/ProblemKindsTest.java - problem counts, examples and printout
- src/test/java/annotate4j/classfile/handler/MinimalClassFile.java - a class file built byte by byte for the tests
- src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java - the documentation guard
### Related Functions
- [Image Sweep](../classfile-handlers/01-image-sweep.md) - the handler under test
- [Instruction Representation Check](../classfile-handlers/02-instruction-representation-check.md) - the check under test
- [Problem Kinds and Reports](../classfile-handlers/03-problem-kinds-and-reports.md) - the report under test
- [Validator Framework and Rule Tests](./05-validator-and-rule-tests.md) - the rule ids the documentation guard cross-checks

## Implementation Notes
The handler tests capture the handlers' output by replacing `System.out` with a `PrintStream`
over a `ByteArrayOutputStream`, and they compile their sources with
`ToolProvider.getSystemJavaCompiler()` in `@BeforeClass`, throwing `SkipException` when no
compiler is present. `DocumentationTest` compiles the documentation examples into a
temporary directory and runs them through a `URLClassLoader`, so an example that drifts
from the API fails the build rather than misleading a reader.
