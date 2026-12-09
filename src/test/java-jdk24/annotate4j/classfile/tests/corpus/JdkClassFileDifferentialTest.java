package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.ClassFileFixtures;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.Operation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.lang.classfile.ClassModel;
import java.lang.classfile.Instruction;
import java.lang.classfile.constantpool.PoolEntry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The differential test of plan task 5.4: every file of the corpus is read twice — by the
 * model of the project and by {@code java.lang.classfile}, the class file API of the JDK
 * (final since JDK 24) — and the two readings are compared: the size of the constant pool
 * and the tag of every entry, the names of the attributes of the class file, of every
 * field, method and {@code Code} attribute in their order (a wrong {@code attribute_length}
 * in either reader desynchronizes its attribute table, so the name sequences diverge), and
 * for every method with code the length of the {@code code[]} array and the offset and the
 * length of every instruction — the instruction boundaries. The test catches the errors a
 * byte-exact round trip can not see: a wrong split of fields of the same total width reads
 * and writes the same bytes.
 * <p>
 * The test uses an API newer than the release level of the project, so it lives in
 * {@code src/test/java-jdk24} and compiles only in the {@code jdk24-differential} Maven
 * profile (off by default):
 * <pre>
 * mvn test -Djdk24-differential -Dtest=JdkClassFileDifferentialTest
 * </pre>
 * The test runs twice: over the files of the corpus, and over the files the renaming of
 * every class of the corpus writes ({@link RenamedCorpus}, plan task 5.7) — the JDK parser
 * reads the files the renaming wrote, a pool entry the renaming added among them.
 *
 * @author Eugene Savin
 */
public class JdkClassFileDifferentialTest {

    /** The differences printed in full; a broken reader differs on thousands of files. */
    private static final int MAX_REPORTED = 20;

    @Test
    public void theModelAgreesWithTheJdkParserOnEveryCorpusFile() throws Exception {
        compareAll("corpus", Corpus.files());
    }

    @Test
    public void theModelAgreesWithTheJdkParserOnEveryFileOfTheRenamedCorpus() throws Exception {
        compareAll("renamed", RenamedCorpus.files());
    }

    @Test
    public void theModelAgreesWithTheJdkParserOnEveryFileOfTheRenamedMembers() throws Exception {
        compareAll("renamed members", RenamedCorpus.memberFiles());
    }

    @Test
    public void theModelAgreesWithTheJdkParserOnEveryFileOfTheRenamedFamilies() throws Exception {
        compareAll("renamed families", RenamedCorpus.familyFiles());
    }

    private static void compareAll(String what, List<Corpus.CorpusFile> corpus) {
        List<String> differences = new ArrayList<>();
        int files = 0;
        for (Corpus.CorpusFile file : corpus) {
            files++;
            try {
                compare(file, differences);
            } catch (Exception e) {
                // a file our model or the JDK parser refuses is a difference too
                differences.add(file.describe() + ": the comparison threw " + e);
            }
        }
        System.out.println("[differential] " + files + " " + what + " files compared with the java.lang.classfile reading: "
                + differences.size() + " differences");
        Assert.assertTrue(files > 1000, "the " + what + " corpus must not be empty, it held " + files + " files");
        String reported = String.join("\n", differences.subList(0, Math.min(differences.size(), MAX_REPORTED)));
        Assert.assertTrue(differences.isEmpty(), differences.size() + " of " + files + " " + what
                + " files differ from the java.lang.classfile reading:\n" + reported);
    }

    private static void compare(Corpus.CorpusFile file, List<String> differences) throws Exception {
        ClassFile ours = ClassFileFixtures.load(file.bytes());
        ClassModel jdk = java.lang.classfile.ClassFile.of().parse(file.bytes());
        List<ConstantPoolItem> pool = ours.getConstantPoolList();

        compareConstantPool(file, ours, jdk, pool, differences);

        compareAttributes(file, "class", ours.getAttributeList(), jdk.attributes(), pool, differences);

        List<Field> ourFields = ours.getFieldList();
        if (ourFields.size() != jdk.fields().size()) {
            difference(file, differences, "fields: the model has " + ourFields.size()
                    + ", java.lang.classfile " + jdk.fields().size());
        } else {
            for (int i = 0; i < ourFields.size(); i++) {
                compareAttributes(file, "field #" + (i + 1), ourFields.get(i).getAttributeList(),
                        jdk.fields().get(i).attributes(), pool, differences);
            }
        }

        List<Method> ourMethods = ours.getMethodList();
        if (ourMethods.size() != jdk.methods().size()) {
            difference(file, differences, "methods: the model has " + ourMethods.size()
                    + ", java.lang.classfile " + jdk.methods().size());
            return;
        }
        for (int i = 0; i < ourMethods.size(); i++) {
            compareAttributes(file, "method #" + (i + 1), ourMethods.get(i).getAttributeList(),
                    jdk.methods().get(i).attributes(), pool, differences);
            compareCode(file, i + 1, ourMethods.get(i), jdk.methods().get(i).code().orElse(null), pool, differences);
        }
    }

    /** The size of the pool and the tag of every position, the second slots of the wide entries included. */
    private static void compareConstantPool(Corpus.CorpusFile file, ClassFile ours, ClassModel jdk,
                                            List<ConstantPoolItem> pool, List<String> differences) {
        int jdkSize = jdk.constantPool().size();
        int ourCount = ours.getConstantPoolCount() & 0xFFFF;
        if (ourCount != jdkSize) {
            difference(file, differences, "constant_pool_count: the model has " + ourCount
                    + ", java.lang.classfile " + jdkSize);
            return;
        }
        Map<Integer, Integer> jdkTags = new HashMap<>();
        for (PoolEntry entry : jdk.constantPool()) {
            jdkTags.put(entry.index(), entry.tag());
        }
        for (int index = 1; index < ourCount; index++) {
            ConstantPoolItem item = pool.get(index - 1);
            Integer jdkTag = jdkTags.get(index);
            if (item == null && jdkTag != null) {
                difference(file, differences, "constant_pool #" + index
                        + ": the model has the empty second slot of a wide entry, java.lang.classfile tag " + jdkTag);
            } else if (item != null && jdkTag == null) {
                difference(file, differences, "constant_pool #" + index
                        + ": the model has tag " + (item.getTag() & 0xFF)
                        + ", java.lang.classfile the second slot of a wide entry");
            } else if (item != null && (item.getTag() & 0xFF) != jdkTag) {
                difference(file, differences, "constant_pool #" + index + ": the model has tag "
                        + (item.getTag() & 0xFF) + ", java.lang.classfile tag " + jdkTag);
            }
        }
    }

    /** The names of the attributes, in the order of the table. */
    private static void compareAttributes(Corpus.CorpusFile file, String where, List<Attribute> ours,
                                          List<java.lang.classfile.Attribute<?>> jdk,
                                          List<ConstantPoolItem> pool, List<String> differences) {
        if (ours.size() != jdk.size()) {
            difference(file, differences, where + ": the model has " + ours.size()
                    + " attributes, java.lang.classfile " + jdk.size());
            return;
        }
        for (int i = 0; i < ours.size(); i++) {
            String ourName = utf8(pool, ours.get(i).getAttributeNameIndex() & 0xFFFF);
            String jdkName = jdk.get(i).attributeName().stringValue();
            if (!ourName.equals(jdkName)) {
                difference(file, differences, where + ", attribute [" + i + "]: the model has «"
                        + ourName + "», java.lang.classfile «" + jdkName + "»");
            }
        }
    }

    /**
     * The length of the {@code code[]} array and the boundary of every instruction: the
     * offset and the length of the k-th instruction must agree, so the two decoders split
     * the array at the same points.
     */
    private static void compareCode(Corpus.CorpusFile file, int methodIndex, Method method,
                                    java.lang.classfile.CodeModel jdkCode,
                                    List<ConstantPoolItem> pool, List<String> differences) {
        CodeAttribute ourCode = null;
        for (Attribute attribute : method.getAttributeList()) {
            if (attribute instanceof CodeAttribute) {
                ourCode = (CodeAttribute) attribute;
            }
        }
        if ((ourCode == null) != (jdkCode == null)) {
            difference(file, differences, "method #" + methodIndex + ": the model "
                    + (ourCode == null ? "has no Code attribute" : "has a Code attribute")
                    + ", java.lang.classfile " + (jdkCode == null ? "has none" : "has one"));
            return;
        }
        if (ourCode == null) {
            return;
        }
        List<Operation> operations = ourCode.getOperationList() == null ? null : ourCode.getOperationList().getOperations();
        if (operations == null) {
            difference(file, differences, "method #" + methodIndex + ": the model could not decode the code[] array: "
                    + ourCode.getOperationListError());
            return;
        }
        List<Instruction> instructions = new ArrayList<>();
        jdkCode.elementList().forEach(element -> {
            if (element instanceof Instruction instruction) {
                instructions.add(instruction);
            }
        });
        if (operations.size() != instructions.size()) {
            difference(file, differences, "method #" + methodIndex + ": the model decodes " + operations.size()
                    + " instructions, java.lang.classfile " + instructions.size());
            return;
        }
        int jdkOffset = 0;
        for (int i = 0; i < operations.size(); i++) {
            Operation operation = operations.get(i);
            int jdkLength = instructions.get(i).sizeInBytes();
            if (operation.getOpcodeOffset() != jdkOffset || operation.getOpcodeLength() != jdkLength) {
                difference(file, differences, "method #" + methodIndex + ", instruction [" + i + "]: the model has "
                        + operation.getMnemonic() + " at " + operation.getOpcodeOffset() + " of "
                        + operation.getOpcodeLength() + " bytes, java.lang.classfile "
                        + instructions.get(i).opcode() + " at " + jdkOffset + " of " + jdkLength + " bytes");
                return; // the boundaries are off; the rest of the method would only repeat it
            }
            jdkOffset += jdkLength;
        }
        if (ourCode.getCode().length != jdkOffset) {
            difference(file, differences, "method #" + methodIndex + ": code_length is "
                    + ourCode.getCode().length + " in the model, the instructions of java.lang.classfile sum to " + jdkOffset);
        }
    }

    private static String utf8(List<ConstantPoolItem> pool, int index) {
        return ((Utf8Info) pool.get(index - 1)).getBytesStr();
    }

    private static void difference(Corpus.CorpusFile file, List<String> differences, String what) {
        differences.add(file.describe() + ": " + what);
    }
}
