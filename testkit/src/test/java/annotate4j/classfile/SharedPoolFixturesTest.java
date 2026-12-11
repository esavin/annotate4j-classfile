package annotate4j.classfile;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Field;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.BootstrapMethod;
import annotate4j.classfile.structure.attribute.BootstrapMethodsAttribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.CommonRefInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.InvokeDynamicInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.Operation;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The preconditions of the shared pool entries of plan task 1.3. The tests of the renaming
 * mechanism — the reference linker (3.2), the class rename (5.2), the strings (5.6), the
 * members (6.2), the record components (6.4) — rest on these: an entry of the constant pool
 * that serves two roles can not be edited in place without changing the other role, and
 * only a fixture whose entry really is shared can prove that the mechanism copies it. Each
 * test here derives the sharing from the bytes of the fixture with nothing of the fixture
 * builder, and checks that the fixture is a sound class file: the model reads it, the
 * validator finds nothing, and the dump is byte for byte the fixture.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class SharedPoolFixturesTest {

    @Test
    public void testOneUtf8IsTheNameOfTheClassAndAStringConstant() throws Exception {
        ClassFile file = sound(SharedPoolFixtures.classNameAndString());

        int nameOfTheClass = ((ClassInfo) entry(file, file.getThisClassIndex())).getNameIndex() & 0xFFFF;
        Assert.assertEquals(utf8(file, (short) nameOfTheClass), SharedPoolFixtures.CLASS_NAME_AND_STRING_CLASS);

        // the constant NAME holds the binary name of its own class, and its String entry points at the same Utf8
        Assert.assertEquals(strings(file, SharedPoolFixtures.CLASS_NAME_AND_STRING_CLASS), List.of(nameOfTheClass),
                "one String constant, and it is the entry that names the class");
        Assert.assertTrue(hasField(file, "NAME", "Ljava/lang/String;"), "the class declares the constant NAME");
    }

    @Test
    public void testOneUtf8IsAFieldDescriptorAndAStringConstant() throws Exception {
        ClassFile file = sound(SharedPoolFixtures.descriptorAndString());

        int descriptor = 0;
        for (Field field : file.getFieldList()) {
            if (utf8(file, field.getNameIndex()).equals("name")) {
                descriptor = field.getDescriptorIndex() & 0xFFFF;
            }
        }
        Assert.assertNotEquals(descriptor, 0, "the class declares the field name");
        Assert.assertEquals(utf8(file, (short) descriptor), SharedPoolFixtures.SHARED_DESCRIPTOR);

        // the constant DESCRIPTOR holds the descriptor of the field, and its String entry points at the same Utf8
        Assert.assertEquals(strings(file, SharedPoolFixtures.SHARED_DESCRIPTOR), List.of(descriptor),
                "one String constant, and it is the descriptor of the field");
        Assert.assertTrue(hasField(file, "DESCRIPTOR", "Ljava/lang/String;"), "the class declares the constant DESCRIPTOR");
    }

    @Test
    public void testOneNameAndTypeIsTheNameAndTypeOfAMethodReferenceAndOfACallSite() throws Exception {
        ClassFile file = sound(SharedPoolFixtures.nameAndTypeOfMemberAndCallSite());

        List<InvokeDynamicInfo> callSites = new ArrayList<InvokeDynamicInfo>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof InvokeDynamicInfo callSite) {
                callSites.add(callSite);
            }
        }
        Assert.assertEquals(callSites.size(), 1, "one lambda, one call site");
        int shared = callSites.get(0).getNameAndTypeIndex() & 0xFFFF;

        // the static method m() is called through a Methodref, and that reference names the same NameAndType
        List<Integer> references = new ArrayList<Integer>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof CommonRefInfo reference && (reference.getNameAndTypeIndex() & 0xFFFF) == shared) {
                references.add(file.getConstantPoolList().indexOf(item) + 1);
            }
        }
        Assert.assertEquals(references.size(), 1, "one member reference shares the NameAndType with the call site");
        Assert.assertEquals(utf8(file, nameIndexOf(file, shared)), "m");
        Assert.assertEquals(utf8(file, descriptorIndexOf(file, shared)), "()L" + SharedPoolFixtures.NAME_AND_TYPE_CLASS + "$F;");
    }

    @Test
    public void testOneStringIsLoadedWithLdcAndIsAnArgumentOfABootstrapMethod() throws Exception {
        ClassFile file = sound(SharedPoolFixtures.stringOfLdcAndBootstrapArgument());

        // the method names() returns the string with ldc
        List<Integer> loaded = new ArrayList<Integer>();
        for (Method method : file.getMethodList()) {
            if (utf8(file, method.getNameIndex()).equals("names")) {
                for (Attribute attribute : method.getAttributeList()) {
                    if (attribute instanceof CodeAttribute code && code.getOperationList() != null) {
                        for (Operation operation : code.getOperationList().getOperations()) {
                            if (operation instanceof LdcOperation ldc) {
                                loaded.add(ldc.getIndex() & 0xFF);
                            }
                        }
                    }
                }
            }
        }
        Assert.assertEquals(loaded.size(), 1, "names() loads one constant");
        int shared = loaded.get(0);
        Assert.assertTrue(file.getConstantPoolList().get(shared - 1) instanceof StringInfo, "the constant of ldc is a String");
        Assert.assertEquals(utf8(file, ((StringInfo) file.getConstantPoolList().get(shared - 1)).getStringIndex()),
                SharedPoolFixtures.SHARED_STRING);

        // and the ObjectMethods bootstrap of the record takes the same String entry as an argument:
        // one bootstrap method, the one the call site of toString points at
        List<Integer> bootstrapsTakingIt = new ArrayList<Integer>();
        for (Attribute attribute : file.getAttributeList()) {
            if (attribute instanceof BootstrapMethodsAttribute table) {
                for (int i = 0; i < table.getBootstrapMethods().size(); i++) {
                    for (Short argument : table.getBootstrapMethods().get(i).getBootstrapArguments()) {
                        if ((argument & 0xFFFF) == shared) {
                            bootstrapsTakingIt.add(i);
                        }
                    }
                }
            }
        }
        Assert.assertEquals(bootstrapsTakingIt.size(), 1, "one bootstrap method takes the String as an argument");
        List<Integer> callSites = new ArrayList<Integer>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof InvokeDynamicInfo callSite) {
                callSites.add(callSite.getBootstrapMethodAttrIndex() & 0xFFFF);
            }
        }
        Assert.assertEquals(callSites.size(), 3, "the call sites of equals, hashCode and toString");
        for (int callSite : callSites) {
            Assert.assertEquals(callSite, bootstrapsTakingIt.get(0), "every call site of the record uses the bootstrap method that takes the String");
        }
    }

    // ---- what the tests derive from the bytes

    /** The fixture must be a sound class file: it reads, it validates clean, and it dumps byte for byte. */
    private static ClassFile sound(byte[] fixture) throws Exception {
        ClassFile file = ClassFileFixtures.load(fixture);
        Assert.assertEquals(ClassFileFixtures.validate(file), List.of(), "the validator finds nothing");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new EntrySizeDumpBuilder(out).dump(file);
        Assert.assertEquals(out.toByteArray(), fixture, "the dump is the fixture, byte for byte");
        return file;
    }

    private static ConstantPoolItem entry(ClassFile file, short index) {
        return file.getConstantPoolList().get((index & 0xFFFF) - 1);
    }

    private static String utf8(ClassFile file, short index) {
        return ((Utf8Info) entry(file, index)).getBytesStr();
    }

    private static short nameIndexOf(ClassFile file, int nameAndType) {
        return ((annotate4j.classfile.structure.constantpool.NameAndTypeInfo) file.getConstantPoolList().get(nameAndType - 1)).getNameIndex();
    }

    private static short descriptorIndexOf(ClassFile file, int nameAndType) {
        return ((annotate4j.classfile.structure.constantpool.NameAndTypeInfo) file.getConstantPoolList().get(nameAndType - 1)).getDescriptorIndex();
    }

    /** The indexes of the String constants whose text is the given one. */
    private static List<Integer> strings(ClassFile file, String text) {
        List<Integer> strings = new ArrayList<Integer>();
        for (ConstantPoolItem item : file.getConstantPoolList()) {
            if (item instanceof StringInfo string) {
                int index = string.getStringIndex() & 0xFFFF;
                if (index >= 1 && index <= file.getConstantPoolList().size()
                        && file.getConstantPoolList().get(index - 1) instanceof Utf8Info utf8 && text.equals(utf8.getBytesStr())) {
                    strings.add(index);
                }
            }
        }
        return strings;
    }

    /** Whether the class declares a field of that name and descriptor. */
    private static boolean hasField(ClassFile file, String field, String descriptor) {
        for (Field declared : file.getFieldList()) {
            if (utf8(file, declared.getNameIndex()).equals(field) && utf8(file, declared.getDescriptorIndex()).equals(descriptor)) {
                return true;
            }
        }
        return false;
    }
}
