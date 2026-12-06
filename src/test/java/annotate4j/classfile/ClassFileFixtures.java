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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
