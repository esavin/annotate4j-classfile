package annotate4j.classfile;

import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.validation.RuleBasedClassFileValidator;
import annotate4j.classfile.validation.Violation;
import annotate4j.core.bin.exceptions.FieldReadException;
import org.testng.SkipException;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Class files for the tests: compiled at run time with the system Java compiler, loaded
 * through the loader of the project, and with the version of the file replaced. The model
 * reads any version, so a copy of a correct file whose bytes 4–7 ({@code minor_version} and
 * {@code major_version} of the {@code ClassFile} structure) are replaced is loaded like any
 * other file and keeps every structure it had — a file of another version.
 *
 * @author Eugene Savin
 */
public final class ClassFileFixtures {

    /** The offset of {@code minor_version} in a class file; {@code major_version} follows it. */
    public static final int VERSION_OFFSET = 4;

    private ClassFileFixtures() {
    }

    /**
     * Compiles the sources — a relative file name to its content — and returns the directory
     * with the class files.
     *
     * @param sources the Java sources, for example {@code "p/Sample.java"}
     * @param options the options of the compiler, for example {@code --release 8}
     * @return the output directory of the compiler
     * @throws IOException when a file can not be written or read
     */
    public static Path compileDirectory(Map<String, String> sources, String... options) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new SkipException("the system Java compiler is not available");
        }
        Path directory = Files.createTempDirectory("annotate4j-classfile-fixtures");
        Path classes = directory.resolve("classes");
        Files.createDirectories(classes);
        List<String> files = new ArrayList<String>();
        for (Map.Entry<String, String> source : sources.entrySet()) {
            Path file = directory.resolve("sources").resolve(source.getKey());
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue(), StandardCharsets.UTF_8);
            files.add(file.toString());
        }
        List<String> arguments = new ArrayList<String>(List.of("-encoding", "UTF-8", "-d", classes.toString()));
        arguments.addAll(List.of(options));
        arguments.addAll(files);
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int result = compiler.run(null, null, err, arguments.toArray(new String[0]));
        if (result != 0) {
            throw new IOException("the sources must compile, javac failed: " + err.toString(StandardCharsets.UTF_8));
        }
        return classes;
    }

    /**
     * Compiles one source and returns the bytes of the class file the compiler names after it.
     *
     * @param name    the simple name of the type: the source is {@code <name>.java}, the class
     *                file {@code <name>.class}
     * @param source  the Java source
     * @param options the options of the compiler, for example {@code --release 8}
     * @return the bytes of {@code <name>.class}
     */
    public static byte[] compile(String name, String source, String... options) throws IOException {
        return Files.readAllBytes(compileDirectory(Map.of(name + ".java", source), options).resolve(name + ".class"));
    }

    /**
     * A class file in the preview class file format of the running JDK — {@code <major>.65535}
     * — compiled from a source that uses a preview feature of the running release: a
     * primitive type in an {@code instanceof} pattern from Java 23 on, a string template
     * in Java 21 and 22.
     *
     * @param name the simple name of the class
     * @return the bytes of {@code <name>.class}, or {@code null} when the running JDK is not
     * one of the releases 21 through 25, where these features are preview
     * @throws IOException when the compiler fails
     */
    public static byte[] compilePreview(String name) throws IOException {
        int feature = Runtime.version().feature();
        if (feature < 21 || feature > 25) {
            return null;
        }
        String source = feature >= 23
                ? "public class " + name + " {\n"
                        + "    public static String describe(Object o) {\n"
                        + "        if (o instanceof int i) { return \"int \" + i; }\n"
                        + "        return \"other\";\n"
                        + "    }\n"
                        + "}\n"
                : "public class " + name + " {\n"
                        + "    public static String describe(Object o) {\n"
                        + "        int i = 1;\n"
                        + "        return java.lang.StringTemplate.STR.\"int \\{i}\";\n"
                        + "    }\n"
                        + "}\n";
        return compile(name, source, "--release", Integer.toString(feature), "--enable-preview");
    }

    /**
     * A copy of the class file with its version replaced.
     *
     * @param classFile the bytes of a class file
     * @param major      the new {@code major_version}
     * @param minor      the new {@code minor_version}
     * @return the copy; {@code classFile} itself is not changed
     */
    public static byte[] withVersion(byte[] classFile, int major, int minor) {
        byte[] copy = classFile.clone();
        copy[VERSION_OFFSET] = (byte) (minor >>> 8);
        copy[VERSION_OFFSET + 1] = (byte) minor;
        copy[VERSION_OFFSET + 2] = (byte) (major >>> 8);
        copy[VERSION_OFFSET + 3] = (byte) major;
        return copy;
    }

    /**
     * Reads a class file from its bytes with the loader of the project.
     *
     * @param classFile the bytes of a class file
     * @return the loaded model
     */
    public static ClassFile load(byte[] classFile) throws FieldReadException {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(classFile)).load();
    }

    /**
     * Validates a class file read from its bytes with every rule of the project.
     *
     * @param classFile the bytes of a class file
     * @return the violations, in the order of the walk
     */
    public static List<Violation> validate(byte[] classFile) throws FieldReadException {
        return validate(load(classFile));
    }

    /**
     * Validates a loaded class file with every rule of the project.
     *
     * @param classFile the model
     * @return the violations, in the order of the walk
     */
    public static List<Violation> validate(ClassFile classFile) {
        return new RuleBasedClassFileValidator().validate(classFile);
    }

    /**
     * The violations of one rule.
     *
     * @param violations the violations of a file
     * @param ruleId     the id of the rule
     * @return the violations with that id, in their order
     */
    public static List<Violation> ofRule(List<Violation> violations, String ruleId) {
        List<Violation> ofRule = new ArrayList<Violation>();
        for (Violation violation : violations) {
            if (violation.ruleId().equals(ruleId)) {
                ofRule.add(violation);
            }
        }
        return ofRule;
    }

    /**
     * The value of a {@code u2} of a class file.
     *
     * @param classFile the bytes of the class file
     * @param offset    the offset of the {@code u2}
     * @return the unsigned value
     */
    public static int u2(byte[] classFile, int offset) {
        return ((classFile[offset] & 0xFF) << 8) | (classFile[offset + 1] & 0xFF);
    }

    /**
     * Replaces a {@code u2} of a copy of the class file.
     *
     * @param classFile the bytes of the class file
     * @param offset    the offset of the {@code u2}
     * @param value     the new value
     * @return the copy; {@code classFile} itself is not changed
     */
    public static byte[] withU2(byte[] classFile, int offset, int value) {
        byte[] copy = classFile.clone();
        copy[offset] = (byte) (value >>> 8);
        copy[offset + 1] = (byte) value;
        return copy;
    }

    /**
     * The offset right after the constant pool of a class file: the place where
     * {@code access_flags} starts.
     *
     * @param classFile the bytes of the class file
     * @return the offset of {@code access_flags}
     */
    public static int afterConstantPool(byte[] classFile) {
        int offset = VERSION_OFFSET + 4;
        int count = u2(classFile, offset);
        offset += 2;
        for (int index = 1; index < count; index++) {
            int tag = classFile[offset] & 0xFF;
            switch (tag) {
                case 1:     // CONSTANT_Utf8: u2 length, bytes
                    offset += 3 + u2(classFile, offset + 1);
                    break;
                case 3, 4:  // CONSTANT_Integer, CONSTANT_Float: u4
                    offset += 5;
                    break;
                case 5, 6:  // CONSTANT_Long, CONSTANT_Double: u4 u4, and a second position
                    offset += 9;
                    index++;
                    break;
                case 7, 8, 16, 19, 20:    // one u2
                    offset += 3;
                    break;
                case 9, 10, 11, 12, 17, 18:   // two u2
                    offset += 5;
                    break;
                case 15:    // CONSTANT_MethodHandle: u1, u2
                    offset += 4;
                    break;
                default:
                    throw new IllegalArgumentException("constant pool entry " + index + " has the unknown tag " + tag);
            }
        }
        return offset;
    }

    /**
     * A class file under construction, for structures no compiler writes into a plain
     * class: the constant pool entry by entry, fields and methods with their attributes,
     * and the attributes of the class by name and body. The class is
     * {@code sample.Sample}, public and super, without interfaces.
     */
    public static final class ClassFileBuilder {

        private final List<byte[]> entries = new ArrayList<byte[]>();
        private final List<Member> fields = new ArrayList<Member>();
        private final List<Member> methods = new ArrayList<Member>();
        private final List<byte[]> attributes = new ArrayList<byte[]>();
        private final int thisClass;
        private final int superClass;
        private int accessFlags = 0x0021;
        private int wideConstants;

        public ClassFileBuilder() {
            thisClass = classEntry(utf8("sample/Sample"));
            superClass = classEntry(utf8("java/lang/Object"));
        }

        /**
         * A raw constant pool entry, from its tag byte on.
         *
         * @param bytes the entry as the file keeps it
         * @return the index of the entry in the pool, from 1
         */
        public int entry(byte[] bytes) {
            entries.add(bytes);
            return entries.size() + wideConstants;
        }

        /** A {@code CONSTANT_Utf8_info} entry: the value in ISO-8859-1. */
        public int utf8(String value) {
            byte[] bytes = value.getBytes(StandardCharsets.ISO_8859_1);
            return entry(bytes(data -> {
                data.writeByte(1);
                data.writeShort(bytes.length);
                data.write(bytes);
            }));
        }

        /** A {@code CONSTANT_Integer_info} (tag 3) or {@code CONSTANT_Float_info} (tag 4) entry. */
        public int constant(int tag, int value) {
            return entry(bytes(data -> {
                data.writeByte(tag);
                data.writeInt(value);
            }));
        }

        /**
         * A {@code CONSTANT_Long_info} (tag 5) or {@code CONSTANT_Double_info} (tag 6)
         * entry; it occupies two positions of the pool.
         */
        public int wideConstant(int tag, long value) {
            int index = entry(bytes(data -> {
                data.writeByte(tag);
                data.writeLong(value);
            }));
            wideConstants++;
            return index;
        }

        /** A {@code CONSTANT_Class_info} entry for the class the name index spells. */
        public int classEntry(int nameIndex) {
            return entry(bytes(data -> {
                data.writeByte(7);
                data.writeShort(nameIndex);
            }));
        }

        /** A {@code CONSTANT_String_info} entry. */
        public int string(int stringIndex) {
            return entry(bytes(data -> {
                data.writeByte(8);
                data.writeShort(stringIndex);
            }));
        }

        /**
         * A {@code CONSTANT_Fieldref_info} (9), {@code CONSTANT_Methodref_info} (10) or
         * {@code CONSTANT_InterfaceMethodref_info} (11) entry.
         */
        public int reference(int tag, int classIndex, int nameAndTypeIndex) {
            return entry(bytes(data -> {
                data.writeByte(tag);
                data.writeShort(classIndex);
                data.writeShort(nameAndTypeIndex);
            }));
        }

        /** A {@code CONSTANT_NameAndType_info} entry. */
        public int nameAndType(int nameIndex, int descriptorIndex) {
            return entry(bytes(data -> {
                data.writeByte(12);
                data.writeShort(nameIndex);
                data.writeShort(descriptorIndex);
            }));
        }

        /** A {@code CONSTANT_MethodHandle_info} entry. */
        public int methodHandle(int referenceKind, int referenceIndex) {
            return entry(bytes(data -> {
                data.writeByte(15);
                data.writeByte(referenceKind);
                data.writeShort(referenceIndex);
            }));
        }

        /** A {@code CONSTANT_MethodType_info} entry. */
        public int methodType(int descriptorIndex) {
            return entry(bytes(data -> {
                data.writeByte(16);
                data.writeShort(descriptorIndex);
            }));
        }

        /**
         * A {@code CONSTANT_Dynamic_info} (17) or {@code CONSTANT_InvokeDynamic_info}
         * (18) entry.
         */
        public int dynamic(int tag, int bootstrapMethodAttrIndex, int nameAndTypeIndex) {
            return entry(bytes(data -> {
                data.writeByte(tag);
                data.writeShort(bootstrapMethodAttrIndex);
                data.writeShort(nameAndTypeIndex);
            }));
        }

        /** A {@code CONSTANT_Module_info} entry. */
        public int module(int nameIndex) {
            return entry(bytes(data -> {
                data.writeByte(19);
                data.writeShort(nameIndex);
            }));
        }

        /** A {@code CONSTANT_Package_info} entry. */
        public int packageEntry(int nameIndex) {
            return entry(bytes(data -> {
                data.writeByte(20);
                data.writeShort(nameIndex);
            }));
        }

        /**
         * The {@code access_flags} of the class.
         *
         * @param flags the flags, {@code 0x0021} by default
         * @return this builder
         */
        public ClassFileBuilder accessFlags(int flags) {
            this.accessFlags = flags;
            return this;
        }

        /**
         * A field of the class.
         *
         * @param accessFlags the {@code access_flags} of the field
         * @param name        the name of the field, added to the constant pool
         * @param descriptor  the descriptor of the field, added to the constant pool
         * @return the field, to give it attributes
         */
        public Member field(int accessFlags, String name, String descriptor) {
            Member member = new Member(accessFlags, name, descriptor);
            fields.add(member);
            return member;
        }

        /**
         * A method of the class.
         *
         * @param accessFlags the {@code access_flags} of the method
         * @param name        the name of the method, added to the constant pool
         * @param descriptor  the descriptor of the method, added to the constant pool
         * @return the method, to give it attributes
         */
        public Member method(int accessFlags, String name, String descriptor) {
            Member member = new Member(accessFlags, name, descriptor);
            methods.add(member);
            return member;
        }

        /**
         * An attribute of the class: its name is added to the constant pool.
         *
         * @param name the attribute name
         * @param info the body of the attribute
         * @return this builder
         */
        public ClassFileBuilder attribute(String name, byte[] info) {
            attributes.add(attributeBytes(name, info.length, info));
            return this;
        }

        /**
         * An attribute of the class with a declared {@code attribute_length} of its own,
         * for the tests of the length rule: the body is written as it is, after the
         * declared length.
         *
         * @param name           the attribute name
         * @param declaredLength the value of the {@code attribute_length} item
         * @param info           the body of the attribute
         * @return this builder
         */
        public ClassFileBuilder attribute(String name, int declaredLength, byte[] info) {
            attributes.add(attributeBytes(name, declaredLength, info));
            return this;
        }

        private byte[] attributeBytes(String name, int declaredLength, byte[] info) {
            int nameIndex = utf8(name);
            byte[] header = bytes(data -> {
                data.writeShort(nameIndex);
                data.writeInt(declaredLength);
            });
            byte[] attribute = Arrays.copyOf(header, header.length + info.length);
            System.arraycopy(info, 0, attribute, header.length, info.length);
            return attribute;
        }

        /**
         * The class file.
         *
         * @param major the {@code major_version}
         * @param minor the {@code minor_version}
         * @return the bytes of the class file
         */
        public byte[] build(int major, int minor) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(out);
            data.writeInt(0xCAFEBABE);
            data.writeShort(minor);
            data.writeShort(major);
            data.writeShort(entries.size() + wideConstants + 1);      // constant_pool_count
            for (byte[] entry : entries) {
                data.write(entry);
            }
            data.writeShort(accessFlags);
            data.writeShort(thisClass);
            data.writeShort(superClass);
            data.writeShort(0);                     // interfaces_count
            data.writeShort(fields.size());         // fields_count
            for (Member field : fields) {
                field.write(data);
            }
            data.writeShort(methods.size());        // methods_count
            for (Member method : methods) {
                method.write(data);
            }
            data.writeShort(attributes.size());     // attributes_count
            for (byte[] attribute : attributes) {
                data.write(attribute);
            }
            return out.toByteArray();
        }

        /**
         * A field or a method of the class under construction: its attributes are added
         * by name and body, and the member is written between the counters of the file.
         */
        public final class Member {

            private final int memberAccessFlags;
            private final int memberNameIndex;
            private final int memberDescriptorIndex;
            private final List<byte[]> memberAttributes = new ArrayList<byte[]>();

            private Member(int accessFlags, String name, String descriptor) {
                this.memberAccessFlags = accessFlags;
                this.memberNameIndex = utf8(name);
                this.memberDescriptorIndex = utf8(descriptor);
            }

            /**
             * An attribute of the member: its name is added to the constant pool.
             *
             * @param name the attribute name
             * @param info the body of the attribute
             * @return this member
             */
            public Member attribute(String name, byte[] info) {
                return attribute(name, info.length, info);
            }

            /**
             * An attribute of the member with a declared {@code attribute_length} of its
             * own, for the tests of the length rule: the body is written as it is, after
             * the declared length.
             *
             * @param name           the attribute name
             * @param declaredLength the value of the {@code attribute_length} item
             * @param info           the body of the attribute
             * @return this member
             */
            public Member attribute(String name, int declaredLength, byte[] info) {
                memberAttributes.add(attributeBytes(name, declaredLength, info));
                return this;
            }

            /**
             * A {@code Code} attribute with the given {@code code[]} array, an empty
             * exception table and no attributes of its own; {@code max_stack} and
             * {@code max_locals} are 8.
             *
             * @param code the {@code code[]} array, instruction by instruction
             * @return this member
             */
            public Member code(byte[] code) {
                return attribute("Code", bytes(data -> {
                    data.writeShort(8);             // max_stack
                    data.writeShort(8);             // max_locals
                    data.writeInt(code.length);
                    data.write(code);
                    data.writeShort(0);             // exception_table_length
                    data.writeShort(0);             // attributes_count
                }));
            }

            private void write(DataOutputStream data) throws IOException {
                data.writeShort(memberAccessFlags);
                data.writeShort(memberNameIndex);
                data.writeShort(memberDescriptorIndex);
                data.writeShort(memberAttributes.size());
                for (byte[] attribute : memberAttributes) {
                    data.write(attribute);
                }
            }
        }

        private interface Writer {
            void write(DataOutputStream data) throws IOException;
        }

        private static byte[] bytes(Writer writer) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                writer.write(new DataOutputStream(out));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return out.toByteArray();
        }
    }

    /**
     * A class file of the given version without a constant, an interface, a field, a method
     * and an attribute: the magic number, the version and zero counters.
     *
     * @param major the {@code major_version}
     * @param minor the {@code minor_version}
     * @return the bytes of the class file
     */
    public static byte[] minimalClassFile(int major, int minor) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeInt(0xCAFEBABE);
        data.writeShort(minor);
        data.writeShort(major);
        data.writeShort(1);                 // constant_pool_count: no entries
        data.writeShort(0);                 // access_flags
        data.writeShort(0);                 // this_class
        data.writeShort(0);                 // super_class
        data.writeShort(0);                 // interfaces_count
        data.writeShort(0);                 // fields_count
        data.writeShort(0);                 // methods_count
        data.writeShort(0);                 // attributes_count
        return out.toByteArray();
    }
}
