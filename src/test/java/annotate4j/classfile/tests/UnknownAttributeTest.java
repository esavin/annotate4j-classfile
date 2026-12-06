package annotate4j.classfile.tests;

import annotate4j.classfile.dump.EntrySizeDumpBuilder;
import annotate4j.classfile.loader.EntrySizeSupportLoader;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.Method;
import annotate4j.classfile.structure.attribute.Attribute;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.ConstantValueAttribute;
import annotate4j.classfile.structure.attribute.ModuleAttribute;
import annotate4j.classfile.structure.attribute.SourceFileAttribute;
import annotate4j.classfile.structure.constantpool.ClassInfo;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.core.exceptions.InheritorNotFoundException;
import annotate4j.core.validation.ValidatorImpl;
import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * An attribute the JVM specification does not define must not make a class file unreadable
 * (JVMS 25, section 4.7.1: a VM is required to silently ignore attributes it does not
 * recognize; the JDK image keeps {@code ModuleTarget}, {@code ModuleHashes} and
 * {@code ModuleResolution} in its {@code module-info.class} files). The model reads such an
 * attribute into {@code UnknownAttribute}, which keeps the body as it is, and writes it back
 * unchanged. Before, the name lookup of {@code Attribute.getInheritor()} failed for every
 * name outside the table of the predefined attributes.
 *
 * @author Eugene Savin
 */
public class UnknownAttributeTest {

    /**
     * {@code annotate4j.classfile.structure.attribute.UnknownAttribute}, addressed by name:
     * the test was written before the class existed and keeps compiling against the code
     * without it.
     */
    private static final String UNKNOWN_ATTRIBUTE = "annotate4j.classfile.structure.attribute.UnknownAttribute";

    /** A name outside the specification, in the reversed-domain form section 4.7.1 recommends. */
    private static final String UNKNOWN_NAME = "Vendor/Debug";

    @Test
    public void testANameOutsideTheTableSelectsUnknownAttribute() throws Exception {
        Assert.assertEquals(attributeNamed("ModuleTarget").getInheritor(), unknownAttributeClass());
        Assert.assertEquals(attributeNamed(UNKNOWN_NAME).getInheritor(), unknownAttributeClass());
        Assert.assertEquals(attributeNamed("").getInheritor(), unknownAttributeClass());
    }

    @Test
    public void testThePredefinedNamesStillSelectTheirClasses() throws Exception {
        Assert.assertEquals(attributeNamed("ConstantValue").getInheritor(), ConstantValueAttribute.class);
        Assert.assertEquals(attributeNamed("Code").getInheritor(), CodeAttribute.class);
        Assert.assertEquals(attributeNamed("Module").getInheritor(), ModuleAttribute.class);
        Assert.assertEquals(attributeNamed("SourceFile").getInheritor(), SourceFileAttribute.class);
    }

    @Test
    public void testANameIndexThatIsNoUtf8ConstantIsStillAnError() throws Exception {
        // the attribute name must be a CONSTANT_Utf8_info: an index that is not one is a broken file
        Utf8Info otherName = new Utf8Info();
        otherName.setBytes("java/lang/Object".getBytes(StandardCharsets.ISO_8859_1));
        ClassInfo classInfo = new ClassInfo();
        classInfo.setNameIndex((short) 1);
        List<ConstantPoolItem> pool = new ArrayList<ConstantPoolItem>();
        pool.add(otherName);
        pool.add(classInfo);
        classInfo.setConstantPoolList(pool);
        Attribute attribute = new Attribute();
        attribute.setAttributeNameIndex((short) 2);
        attribute.setConstantPoolList(pool);
        try {
            attribute.getInheritor();
            Assert.fail("an attribute_name_index that leads to a CONSTANT_Class_info must not select a class");
        } catch (InheritorNotFoundException e) {
            Assert.assertTrue(e.getMessage().contains("attribute_name_index is 2"), e.getMessage());
            Assert.assertTrue(e.getMessage().contains("constant pool"), e.getMessage());
        }
    }

    @Test
    public void testUnknownAttributeIsAmongTheInheritorsAndIsValidated() throws Exception {
        Attribute attribute = attributeNamed("Code");
        Assert.assertTrue(attribute.getInheritors().contains(unknownAttributeClass()),
                "getInheritors must list " + UNKNOWN_ATTRIBUTE + " so that the core validator walks it, got "
                        + attribute.getInheritors());
        // the class passes the same validation as the rest of the model
        new ValidatorImpl().validate(ClassFile.class);
        new ValidatorImpl().validate(unknownAttributeClass());
    }

    @Test
    public void testAClassFileWithANonStandardAttributeIsReadAndWrittenBack() throws Exception {
        byte[] info = {0x01, 0x02, 0x03, (byte) 0xFF};
        byte[] bytes = minimalClassFile(UNKNOWN_NAME, info);
        ClassFile classFile = load(bytes);
        Assert.assertEquals(classFile.getAttributeList().size(), 1);
        Attribute attribute = classFile.getAttributeList().get(0);
        Assert.assertEquals(attribute.getClass(), unknownAttributeClass());
        Assert.assertEquals(attribute.getClass().getMethod("getName").invoke(attribute), UNKNOWN_NAME);
        Assert.assertEquals(attribute.getClass().getMethod("getInfo").invoke(attribute), info, "the body, unchanged");
        Assert.assertEquals(attribute.getAttributeLength(), info.length);
        Assert.assertTrue(String.valueOf(attribute).contains(UNKNOWN_NAME), "toString names the attribute: " + attribute);
        Assert.assertEquals(dump(classFile), bytes, "the non-standard attribute is written back as it was read");
    }

    @Test
    public void testANonStandardAttributeInEveryAttributeTableIsKept() throws Exception {
        // section 4.7.1 names the four tables a new attribute may appear in: the class file,
        // a field, a method and the Code attribute
        ClassFile classFile = load(classFileWithUnknownAttributeInEveryTable());
        List<Attribute> unknown = new ArrayList<Attribute>();
        unknown.addAll(classFile.getFieldList().get(0).getAttributeList());
        Method method = classFile.getMethodList().get(0);
        for (Attribute attribute : method.getAttributeList()) {
            if (attribute instanceof CodeAttribute) {
                unknown.addAll(((CodeAttribute) attribute).getAttributeList());
            } else {
                unknown.add(attribute);
            }
        }
        unknown.addAll(classFile.getAttributeList());
        Assert.assertEquals(unknown.size(), 4, "one non-standard attribute in each table, got " + unknown);
        byte[] expectedBody = {1};
        for (Attribute attribute : unknown) {
            Assert.assertEquals(attribute.getClass(), unknownAttributeClass(), String.valueOf(attribute));
            Assert.assertEquals(attribute.getClass().getMethod("getName").invoke(attribute), UNKNOWN_NAME);
            Assert.assertEquals(attribute.getClass().getMethod("getInfo").invoke(attribute), expectedBody,
                    "the bodies 1, 2, 3, 4 tell the four copies apart");
            expectedBody[0]++;
        }
        Assert.assertEquals(dump(classFile), classFileWithUnknownAttributeInEveryTable(),
                "the file is written back byte for byte");
    }

    @Test
    public void testEveryModuleInfoOfTheRunningJdkIsReadAndWrittenBack() throws Exception {
        // the module-info.class files of the jrt image all carry ModuleTarget, a few also
        // ModuleHashes or ModuleResolution
        FileSystem jrt = FileSystems.getFileSystem(URI.create("jrt:/"));
        int checked = 0;
        Set<String> unknownNames = new TreeSet<String>();
        try (DirectoryStream<Path> modules = Files.newDirectoryStream(jrt.getPath("/modules"))) {
            for (Path module : modules) {
                Path moduleInfo = module.resolve("module-info.class");
                if (!Files.isRegularFile(moduleInfo)) {
                    continue;
                }
                byte[] bytes = Files.readAllBytes(moduleInfo);
                ClassFile classFile = load(bytes);
                for (Attribute attribute : classFile.getAttributeList()) {
                    if (attribute.getClass().getName().equals(UNKNOWN_ATTRIBUTE)) {
                        unknownNames.add((String) attribute.getClass().getMethod("getName").invoke(attribute));
                    }
                }
                Assert.assertEquals(dump(classFile), bytes, moduleInfo + " must be written back byte for byte");
                checked++;
            }
        }
        Assert.assertTrue(checked > 50, "the image is expected to carry dozens of modules, found " + checked);
        Assert.assertTrue(unknownNames.containsAll(Set.of("ModuleTarget", "ModuleHashes", "ModuleResolution")),
                "ModuleTarget, ModuleHashes and ModuleResolution must arrive as " + UNKNOWN_ATTRIBUTE + ", got "
                        + unknownNames);
    }

    private static Class<?> unknownAttributeClass() {
        try {
            return Class.forName(UNKNOWN_ATTRIBUTE);
        } catch (ClassNotFoundException e) {
            Assert.fail("an attribute the specification does not define must be read into " + UNKNOWN_ATTRIBUTE
                    + " (JVMS 25, section 4.7.1) instead of failing the load");
            return null;
        }
    }

    /** An {@code Attribute} whose name index leads to a UTF-8 constant with the given name. */
    private static Attribute attributeNamed(String name) {
        Utf8Info utf8 = new Utf8Info();
        utf8.setBytes(name.getBytes(StandardCharsets.ISO_8859_1));
        List<ConstantPoolItem> pool = new ArrayList<ConstantPoolItem>();
        pool.add(utf8);
        Attribute attribute = new Attribute();
        attribute.setAttributeNameIndex((short) 1);
        attribute.setConstantPoolList(pool);
        return attribute;
    }

    private static ClassFile load(byte[] bytes) throws Exception {
        return (ClassFile) new EntrySizeSupportLoader(new ByteArrayInputStream(bytes)).load();
    }

    private static byte[] dump(Object classFile) throws Exception {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            new EntrySizeDumpBuilder(out).dump(classFile);
            return out.toByteArray();
        }
    }

    /** Writes an {@code attribute_info}: the name index, the length and the body. */
    private static void writeAttribute(DataOutputStream data, int nameIndex, byte[] info) throws IOException {
        data.writeShort(nameIndex);
        data.writeInt(info.length);
        data.write(info);
    }

    /**
     * A class file of version 52.0 without interfaces, fields and methods, with one
     * attribute in the class attribute table.
     */
    private static byte[] minimalClassFile(String attributeName, byte[] info) throws IOException {
        ConstantPool pool = new ConstantPool();
        int thisClass = pool.classEntry(pool.utf8("Minimal"));
        int superClass = pool.classEntry(pool.utf8("java/lang/Object"));
        int name = pool.utf8(attributeName);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeInt(0xCAFEBABE);
        data.writeShort(0);                 // minor_version
        data.writeShort(52);                // major_version
        pool.writeTo(data);
        data.writeShort(0x0021);            // access_flags: public super
        data.writeShort(thisClass);
        data.writeShort(superClass);
        data.writeShort(0);                 // interfaces_count
        data.writeShort(0);                 // fields_count
        data.writeShort(0);                 // methods_count
        data.writeShort(1);                 // attributes_count
        writeAttribute(data, name, info);
        return out.toByteArray();
    }

    /**
     * A class file of version 52.0 with one field and one constructor whose {@code Code}
     * attribute consists of a {@code return}. A non-standard attribute with the body
     * {@code 01} is in the attribute table of the field, {@code 02} in the one of the
     * {@code Code} attribute, {@code 03} in the one of the constructor and {@code 04} in the
     * one of the class file.
     */
    private static byte[] classFileWithUnknownAttributeInEveryTable() throws IOException {
        ConstantPool pool = new ConstantPool();
        int thisClass = pool.classEntry(pool.utf8("Minimal"));
        int superClass = pool.classEntry(pool.utf8("java/lang/Object"));
        int unknown = pool.utf8(UNKNOWN_NAME);
        int fieldName = pool.utf8("value");
        int fieldDescriptor = pool.utf8("I");
        int constructor = pool.utf8("<init>");
        int constructorDescriptor = pool.utf8("()V");
        int code = pool.utf8("Code");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeInt(0xCAFEBABE);
        data.writeShort(0);                 // minor_version
        data.writeShort(52);                // major_version
        pool.writeTo(data);
        data.writeShort(0x0021);            // access_flags: public super
        data.writeShort(thisClass);
        data.writeShort(superClass);
        data.writeShort(0);                 // interfaces_count
        data.writeShort(1);                 // fields_count
        data.writeShort(0x0002);            // field_info: private
        data.writeShort(fieldName);
        data.writeShort(fieldDescriptor);
        data.writeShort(1);                 // attributes_count
        writeAttribute(data, unknown, new byte[]{1});
        data.writeShort(1);                 // methods_count
        data.writeShort(0x0002);            // method_info: private
        data.writeShort(constructor);
        data.writeShort(constructorDescriptor);
        data.writeShort(2);                 // attributes_count
        data.writeShort(code);              // Code_attribute
        data.writeInt(2 + 2 + 4 + 1 + 2 + 2 + 6 + 1);    // attribute_length
        data.writeShort(0);                 // max_stack
        data.writeShort(0);                 // max_locals
        data.writeInt(1);                   // code_length
        data.writeByte(0xB1);               // return
        data.writeShort(0);                 // exception_table_length
        data.writeShort(1);                 // attributes_count
        writeAttribute(data, unknown, new byte[]{2});
        writeAttribute(data, unknown, new byte[]{3});
        data.writeShort(1);                 // attributes_count
        writeAttribute(data, unknown, new byte[]{4});
        return out.toByteArray();
    }

    /** The constant pool of a class file under construction: the raw entries, entry {@code i} has the index {@code i + 1}. */
    private static final class ConstantPool {
        private final List<byte[]> entries = new ArrayList<byte[]>();

        int utf8(String value) throws IOException {
            byte[] bytes = value.getBytes(StandardCharsets.ISO_8859_1);
            return entry(data -> {
                data.writeByte(1);          // CONSTANT_Utf8
                data.writeShort(bytes.length);
                data.write(bytes);
            });
        }

        int classEntry(int nameIndex) throws IOException {
            return entry(data -> {
                data.writeByte(7);          // CONSTANT_Class
                data.writeShort(nameIndex);
            });
        }

        private int entry(EntryWriter writer) throws IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            writer.write(new DataOutputStream(out));
            entries.add(out.toByteArray());
            return entries.size();
        }

        void writeTo(DataOutputStream data) throws IOException {
            data.writeShort(entries.size() + 1);          // constant_pool_count
            for (byte[] entry : entries) {
                data.write(entry);
            }
        }

        private interface EntryWriter {
            void write(DataOutputStream data) throws IOException;
        }
    }
}
