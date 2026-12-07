# Instruction Layer Function

## Description

Derives the instructions of a `Code` attribute from its `code[]` array: an ordered list
of `Operation` objects, one per instruction, where every operation knows its opcode, its
mnemonic, its offset in `code[]` and its length in bytes. The list is a *derived*
representation — it does not take part in reading and writing the class file: the raw
`code[]` bytes are what the file is written back from, so a `code[]` array the model
cannot decode costs the list, never the file.

## Key Features

- **Decoded on load, by the core loader.** `CodeAttribute.setCode(byte[])` is called by
  the loader of the class file when it has read the `code[]` item; it creates an
  `OperationList` over the array and reads the instructions with
  `OperationListLoader` — the generic loading loop of core over a stream of the `code[]`
  bytes. The class of each instruction is selected by its opcode, as core selects an
  inheritor (`Operation.getInheritor()`); there is one class per instruction of section
  6.5 of the JVM specification.
- **Offset and length of every instruction.** `OperationListLoader` publishes the offset
  of the instruction it is about to read in the root list
  (`OperationList.setCurrentOpcodeOffset`) — `tableswitch` and `lookupswitch` compute
  their padding from it while they are being read — and stores the offset and the length
  on the instruction after the read: `Operation.getOpcodeOffset()` and
  `Operation.getOpcodeLength()` (both `-1` for an instruction that was not read from a
  `code[]` array). The position comes from the byte counter of the stream, so the padding
  of a switch is right after an `arraylength`, a `wide` or any other instruction.
- **The state of a decode belongs to the list, not to a static field.** Two lists can be
  decoded at the same time: concurrent loads do not interfere.
- **The list, or the reason there is none.** `CodeAttribute.getOperationList()` is
  `null` when the `code[]` array could not be decoded — an undefined opcode, an
  instruction truncated at the end of the array; `CodeAttribute.getOperationListError()`
  then holds a `FieldReadException` that names the offset of the instruction that failed.
  The file itself is read and written back byte for byte.
- **Mnemonics.** `Operation.getMnemonic()` is the name of the instruction as section 6.5
  spells it; `OpcodeMap.get(byte)` maps an opcode to the same names.
- **An independent walker as the oracle.** `InstructionWalker.walk(byte[])` decodes a
  `code[]` array by the length table of section 6.5 and by nothing else — it uses no code
  of the instruction model — and reports the offsets of the instructions, or
  `undecodable at offset N` with the instructions found before the problem. A list of
  the model that does not agree with a walk of the same array is silently wrong; the
  tests and `ImageSweep --ops` compare the two.
- **The check of the sweep.** `InstructionCheck` (the `--ops` option of `ImageSweep`)
  reports, for every `Code` attribute of every file of a source: (a) a missing operation
  list, (b) an instruction whose `toString()` throws, (c) a list whose count differs
  from the walk of `InstructionWalker`, and an array the walker itself cannot decode.

## Related Documentation

### Technical Details
- [One Model for Every Version](../design/01-one-model-for-every-version.md) - what the loader does with a `code[]` it cannot decode
- [Test Corpus](../design/02-test-corpus.md) - `ImageSweep --ops` over the image of the JDK

### Source Files
- src/main/java/annotate4j/classfile/structure/attribute/CodeAttribute.java - `setCode` derives the list; `getOperationList()` and `getOperationListError()`
- src/main/java/annotate4j/classfile/structure/operation/OperationList.java - the list of the instructions of one `code[]` array
- src/main/java/annotate4j/classfile/structure/operation/Operation.java - the base of the instructions: dispatch by opcode, offset and length
- src/main/java/annotate4j/classfile/loader/OperationListLoader.java - the loader of the list: publishes the offsets, stores the lengths
- src/main/java/annotate4j/classfile/utils/OpcodeMap.java - the mnemonics of section 6.5
- src/main/java/annotate4j/classfile/utils/InstructionWalker.java - the independent decoder of `code[]`
- src/main/java/annotate4j/classfile/handler/InstructionCheck.java - the `--ops` check of the sweep
- src/main/java/annotate4j/classfile/handler/ImageSweep.java - the round-trip sweep with `--ops`
- src/main/java/annotate4j/classfile/worker/OpcodeWorker.java - prints the instructions of the methods
- src/test/java/annotate4j/classfile/tests/OperationListLoaderTest.java - TestNG test: the state of the decode is in the root list
- src/test/java/annotate4j/classfile/tests/SwitchAlignmentTest.java - TestNG test: the padding of both kinds of switch in every alignment
- src/test/java/annotate4j/classfile/tests/OperationLengthTest.java - TestNG test: the length of every opcode through the real loader
- src/test/java/annotate4j/classfile/tests/OpcodeNameTest.java - TestNG test: the mnemonic of every opcode against `OpcodeMap`
- src/test/java/annotate4j/classfile/tests/OperationListConcurrencyTest.java - TestNG test: concurrent decodes do not interfere
- src/test/java/annotate4j/classfile/tests/UnsignedPoolIndexTest.java - TestNG test: a pool operand of 128 and of 32768 and above prints unsigned
- src/test/java/annotate4j/classfile/tests/CodeAttributeErrorTest.java - TestNG test: an undecodable `code[]` keeps the file intact and reports the offset
- src/test/java/annotate4j/classfile/utils/InstructionWalkerTest.java - TestNG test: the walker against the length table
- src/test/java/annotate4j/classfile/utils/InstructionWalkerCompiledCodeTest.java - TestNG test: the walker on real bytecode
- src/test/java/annotate4j/classfile/handler/InstructionCheckTest.java - TestNG test: what the `--ops` check counts
- src/test/java/annotate4j/classfile/handler/ImageSweepTest.java - TestNG test: the sweep with `--ops`

### Related Functions
- [Class File Loading and Dumping](./01-class-file-loading-and-dumping.md) - the loader that calls `setCode`
- [Validator](./03-validator.md) - rules S-05 and V-06 visit the instructions of a decoded list

## Implementation Notes

The example below lists the instructions of its own class file. It is compiled and
executed by `DocumentationTest`
(`src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java`), so it always
matches the current public API:

```java
import annotate4j.classfile.ClassFileDescriptor;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.Operation;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;

public class InstructionListExample {

    public static void main(String[] args) throws Exception {
        byte[] bytes;
        try (InputStream in = InstructionListExample.class.getResourceAsStream("InstructionListExample.class")) {
            bytes = in.readAllBytes();
        }
        ClassFile classFile;
        try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
            classFile = (ClassFile) new ClassFileDescriptor().getLoader(in).load();
        }

        int instructions = 0;
        for (Method method : classFile.getMethodList()) {
            for (Attribute attribute : method.getAttributeList()) {
                // a code[] the model cannot decode has no list: getOperationListError() says why
                if (attribute instanceof CodeAttribute code && code.getOperationList() != null) {
                    List<Operation> operations = code.getOperationList().getOperations();
                    Operation last = operations.get(operations.size() - 1);
                    instructions += operations.size();
                    System.out.println(methodName(classFile, method) + ": " + operations.size()
                            + " instructions; the last one at code[" + last.getOpcodeOffset() + "], "
                            + last.getOpcodeLength() + " byte(s), " + last.getMnemonic());
                }
            }
        }
        System.out.println(instructions + " instructions in " + bytes.length + " bytes of class file");
    }

    /** The name of the method as its CONSTANT_Utf8_info spells it; the index is a u2 kept in a short. */
    private static String methodName(ClassFile classFile, Method method) {
        ConstantPoolItem item = classFile.getConstantPoolList().get((method.getNameIndex() & 0xFFFF) - 1);
        return ((Utf8Info) item).getBytesStr();
    }
}
```

`OperationList` is read as a structure of one field — the list of the instructions,
until the end of the stream of the `code[]` bytes — and the operations are injected with
the array and with the list itself:

```java
@FieldOrder(index = 1)
@ContainerSize(untilEof = true)
@Inject(fieldName = "code")
@Inject(fieldName = "operationList")
List<Operation> operations;
```

The operations are not part of the `ClassFile` graph the class file loader reads: a
walker of the model that follows the `@FieldOrder` fields never reaches them, and a
dumper never writes them.

---
*Last updated: 2026-12-07*
*Areas: annotate4j.classfile.structure.operation, annotate4j.classfile.loader*
