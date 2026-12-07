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
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.core.bin.dump.exceptions.FieldWriteException;
import annotate4j.core.bin.exceptions.FieldReadException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Class files with one entry of the constant pool shared by two roles (plan task 1.3). A
 * shared entry is what the renaming mechanism must copy instead of editing in place: an
 * edit in place would change the other role with it. {@code javac} shares an entry only
 * when two constants are the same bytes, so each fixture is compiled from sources that
 * make the two roles coincide; the builder then makes sure of the sharing — the index that
 * does not already point at the shared entry is set with a setter — and dumps the file.
 * The sharing itself is asserted by {@code SharedPoolFixturesTest} from the bytes of the
 * fixture, with nothing of this class.
 *
 * @author Eugene Savin
 */
public final class SharedPoolFixtures {

    /** The class whose binary name is a string constant of its own. */
    public static final String CLASS_NAME_AND_STRING_CLASS = "pkg/Named";

    /** The class whose field descriptor {@code Ljava/lang/String;} is a string constant of its own. */
    public static final String DESCRIPTOR_AND_STRING_CLASS = "pkg/Described";

    /** The field descriptor the fixture {@link #descriptorAndString()} shares with a string. */
    public static final String SHARED_DESCRIPTOR = "Ljava/lang/String;";

    /** The class whose call site of a lambda names the same {@code NameAndType} as a method reference. */
    public static final String NAME_AND_TYPE_CLASS = "pkg/Site";

    /** The record whose bootstrap methods take the string {@code x;y} that one of its methods loads with {@code ldc}. */
    public static final String STRING_CLASS = "pkg/Point";

    /** The string the fixture {@link #stringOfLdcAndBootstrapArgument()} shares. */
    public static final String SHARED_STRING = "x;y";

    private SharedPoolFixtures() {
    }

    /**
     * A class file in which one {@code CONSTANT_Utf8_info} is the binary name of the class
     * — the name its {@code this_class} names — and the value of the constant {@code NAME}
     * of the class.
     *
     * @return the bytes of the class file of {@code pkg/Named}
     * @throws IOException when the sources do not compile
     */
    public static byte[] classNameAndString() throws IOException {
        return compiled("pkg/Named", "package pkg;\n\npublic class Named {\n"
                + "    public static final String NAME = \"" + CLASS_NAME_AND_STRING_CLASS + "\";\n"
                + "    public static String name;\n}\n", file -> {
                    ClassInfo own = (ClassInfo) entry(file, file.getThisClassIndex());
                    for (ConstantPoolItem item : file.getConstantPoolList()) {
                        if (item instanceof StringInfo string && utf8(file, string.getStringIndex()).equals(CLASS_NAME_AND_STRING_CLASS)) {
                            string.setStringIndex(own.getNameIndex());
                        }
                    }
                }, "--release", "8");
    }

    /**
     * A class file in which one {@code CONSTANT_Utf8_info} is the descriptor of the field
     * {@code name} and the value of the constant {@code DESCRIPTOR} of the class.
     *
     * @return the bytes of the class file of {@code pkg/Described}
     * @throws IOException when the sources do not compile
     */
    public static byte[] descriptorAndString() throws IOException {
        return compiled("pkg/Described", "package pkg;\n\npublic class Described {\n"
                + "    public static final String DESCRIPTOR = \"" + SHARED_DESCRIPTOR + "\";\n"
                + "    public static String name;\n}\n", file -> {
                    short descriptor = field(file, "name").getDescriptorIndex();
                    for (ConstantPoolItem item : file.getConstantPoolList()) {
                        if (item instanceof StringInfo string && utf8(file, string.getStringIndex()).equals(SHARED_DESCRIPTOR)) {
                            string.setStringIndex(descriptor);
                        }
                    }
                }, "--release", "8");
    }

    /**
     * A class file in which one {@code CONSTANT_NameAndType_info} is named by the
     * {@code CONSTANT_Methodref_info} of the static method {@code m()} and by the
     * {@code CONSTANT_InvokeDynamic_info} of the lambda that method returns: both are
     * {@code m:()Lpkg/Site$F;}.
     *
     * @return the bytes of the class file of {@code pkg/Site}
     * @throws IOException when the sources do not compile
     */
    public static byte[] nameAndTypeOfMemberAndCallSite() throws IOException {
        return compiled("pkg/Site", "package pkg;\n\npublic class Site {\n"
                + "    interface F {\n        Object m(Object o);\n    }\n\n"
                + "    /** The same name and the same descriptor as the call site of the lambda. */\n"
                + "    public static F m() {\n        return o -> o;\n    }\n\n"
                + "    public static F make() {\n        return m();\n    }\n}\n", file -> {
                    InvokeDynamicInfo callSite = null;
                    for (ConstantPoolItem item : file.getConstantPoolList()) {
                        if (item instanceof InvokeDynamicInfo dynamic) {
                            callSite = dynamic;
                        }
                    }
                    if (callSite == null) {
                        throw new IllegalStateException("the lambda gives a call site");
                    }
                    for (ConstantPoolItem item : file.getConstantPoolList()) {
                        if (item instanceof CommonRefInfo reference && sameNameAndType(file, reference, callSite)) {
                            callSite.setNameAndTypeIndex(reference.getNameAndTypeIndex());
                            return;
                        }
                    }
                    throw new IllegalStateException("no method reference names the NameAndType of the call site");
                }, "--release", "8");
    }

    /**
     * A class file of the record {@code pkg/Point} in which one
     * {@code CONSTANT_String_info} — {@code "x;y"} — is loaded with {@code ldc} by the
     * method {@code names()} of the record and is an argument of the bootstrap methods of
     * {@code equals}, {@code hashCode} and {@code toString} of the record.
     *
     * @return the bytes of the class file of {@code pkg/Point}
     * @throws IOException when the sources do not compile
     */
    public static byte[] stringOfLdcAndBootstrapArgument() throws IOException {
        return compiled("pkg/Point", "package pkg;\n\npublic record Point(int x, int y) {\n"
                + "    public static String names() {\n        return \"" + SHARED_STRING + "\";\n    }\n}\n", file -> {
                    int loaded = -1;
                    for (Method method : file.getMethodList()) {
                        if ("names".equals(utf8(file, method.getNameIndex()))) {
                            for (Attribute attribute : method.getAttributeList()) {
                                if (attribute instanceof CodeAttribute code && code.getOperationList() != null) {
                                    for (Operation operation : code.getOperationList().getOperations()) {
                                        if (operation instanceof LdcOperation ldc) {
                                            loaded = ldc.getIndex() & 0xFF;
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (loaded < 1) {
                        throw new IllegalStateException("names() loads one constant");
                    }
                    for (Attribute attribute : file.getAttributeList()) {
                        if (attribute instanceof BootstrapMethodsAttribute bootstraps && bootstraps.getBootstrapMethods() != null) {
                            for (BootstrapMethod bootstrap : bootstraps.getBootstrapMethods()) {
                                List<Short> arguments = bootstrap.getBootstrapArguments();
                                for (int i = 0; arguments != null && i < arguments.size(); i++) {
                                    ConstantPoolItem argument = file.getConstantPoolList().get((arguments.get(i) & 0xFFFF) - 1);
                                    if (argument instanceof StringInfo string && SHARED_STRING.equals(utf8(file, string.getStringIndex()))) {
                                        arguments.set(i, (short) loaded);
                                    }
                                }
                            }
                        }
                    }
                }, "--release", "17");
    }

    // ---- the making of a fixture

    /** What a fixture does to the loaded model before it is dumped: it puts the shared index right. */
    @FunctionalInterface
    private interface Sharing {

        void share(ClassFile file);
    }

    /**
     * Compiles the source of the class, loads the class file, lets the sharing put the
     * indexes right, and dumps the file: the fixture is what the model writes back.
     */
    private static byte[] compiled(String topClass, String source, Sharing sharing, String... options) throws IOException {
        Path classes = ClassFileFixtures.compileDirectory(Map.of(topClass + ".java", source), options);
        byte[] bytes = Files.readAllBytes(classes.resolve(topClass + ".class"));
        ClassFile file;
        try {
            file = ClassFileFixtures.load(bytes);
        } catch (FieldReadException e) {
            throw new IOException("the class file of " + topClass + " must read", e);
        }
        sharing.share(file);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            new EntrySizeDumpBuilder(out).dump(file);
        } catch (FieldWriteException e) {
            throw new IOException("the model of " + topClass + " must write back", e);
        }
        return out.toByteArray();
    }

    /** The entry of the pool behind an index the model keeps in a {@code short}. */
    private static ConstantPoolItem entry(ClassFile file, short index) {
        return file.getConstantPoolList().get((index & 0xFFFF) - 1);
    }

    private static String utf8(ClassFile file, short index) {
        return ((Utf8Info) entry(file, index)).getBytesStr();
    }

    private static Field field(ClassFile file, String name) {
        for (Field field : file.getFieldList()) {
            if (name.equals(utf8(file, field.getNameIndex()))) {
                return field;
            }
        }
        throw new IllegalStateException("no field " + name);
    }

    /** Whether a member reference and a call site name the same name and the same descriptor. */
    private static boolean sameNameAndType(ClassFile file, CommonRefInfo reference, InvokeDynamicInfo callSite) {
        NameAndTypeInfo ofReference = (NameAndTypeInfo) entry(file, reference.getNameAndTypeIndex());
        NameAndTypeInfo ofCallSite = (NameAndTypeInfo) entry(file, callSite.getNameAndTypeIndex());
        return utf8(file, ofReference.getNameIndex()).equals(utf8(file, ofCallSite.getNameIndex()))
                && utf8(file, ofReference.getDescriptorIndex()).equals(utf8(file, ofCallSite.getDescriptorIndex()));
    }
}
