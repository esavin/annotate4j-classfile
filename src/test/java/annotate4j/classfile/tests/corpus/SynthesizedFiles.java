package annotate4j.classfile.tests.corpus;

import annotate4j.classfile.tests.corpus.Corpus.CorpusFile;
import annotate4j.classfile.tests.corpus.Corpus.Source;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * The two class files of the corpus that no compiler writes, built byte by byte (plan
 * task 4.2, {@code SpecCoverageTest}): a class of version 55.0 with a
 * {@code CONSTANT_Dynamic_info} entry — {@code javac} never emits a dynamic constant —
 * and a {@code module-info} of version 53.0 with the {@code ModulePackages} and
 * {@code ModuleMainClass} attributes, which only the {@code jar} tool adds to a module
 * descriptor. Both files follow the JVM specification: the dynamic constant is loaded
 * with {@code ldc} from a {@code Code} attribute and resolved through a
 * {@code BootstrapMethods} attribute, and the module descriptor requires
 * {@code java.base} without {@code ACC_STATIC_PHASE}.
 */
final class SynthesizedFiles implements Source {

    @Override
    public String name() {
        return "synthesized";
    }

    @Override
    public List<CorpusFile> files() throws IOException {
        return List.of(
                new CorpusFile(name(), "sample/Condy.class", condy()),
                new CorpusFile(name(), "module-info.class", moduleInfo()));
    }

    /**
     * A public class {@code sample.Condy} of version 55.0: a static method whose
     * {@code Code} attribute loads a {@code CONSTANT_Dynamic_info} of type {@code int},
     * and the {@code BootstrapMethods} attribute with one bootstrap method — a
     * {@code MethodHandle} of kind 6 to a static method of the class itself.
     */
    private static byte[] condy() throws IOException {
        Pool pool = new Pool();
        int bootstrapName = pool.utf8("bootstrap");
        int bootstrapDescriptor = pool.utf8("(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/Class;)Ljava/lang/Object;");
        int thisName = pool.utf8("sample/Condy");
        int thisClass = pool.clazz(thisName);
        int superClass = pool.clazz(pool.utf8("java/lang/Object"));
        int bootstrapRef = pool.reference(10, thisClass, pool.nameAndType(bootstrapName, bootstrapDescriptor));
        int bootstrapHandle = pool.methodHandle(6, bootstrapRef);
        int valueName = pool.utf8("value");
        int valueDescriptor = pool.utf8("I");
        int dynamic = pool.dynamic(0, pool.nameAndType(valueName, valueDescriptor));
        int readName = pool.utf8("read");
        int codeName = pool.utf8("Code");
        int bootstrapMethodsName = pool.utf8("BootstrapMethods");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeInt(0xCAFEBABE);
        data.writeShort(0);                     // minor_version
        data.writeShort(55);                    // major_version: CONSTANT_Dynamic needs 55.0
        pool.write(data);
        data.writeShort(0x0021);                // ACC_PUBLIC | ACC_SUPER
        data.writeShort(thisClass);
        data.writeShort(superClass);
        data.writeShort(0);                     // interfaces_count
        data.writeShort(0);                     // fields_count
        data.writeShort(2);                     // methods_count
        // the bootstrap method: static Object bootstrap(Lookup, String, Class) { return null; }
        data.writeShort(0x0009);                // ACC_PUBLIC | ACC_STATIC
        data.writeShort(bootstrapName);
        data.writeShort(bootstrapDescriptor);
        data.writeShort(1);                     // attributes_count
        writeCodeAttribute(data, codeName, 1, 4, new byte[]{0x01, (byte) 0xB0});
        // the reader: static int read() { return <the dynamic constant>; }
        data.writeShort(0x0009);
        data.writeShort(readName);
        data.writeShort(valueDescriptor);
        data.writeShort(1);
        writeCodeAttribute(data, codeName, 1, 0,
                new byte[]{(byte) 0x12, (byte) dynamic, 0x57, (byte) 0xAC});   // ldc #dynamic; pop; ireturn
        data.writeShort(1);                     // attributes_count of the class
        byte[] bootstrapMethods = bytes(body -> {
            body.writeShort(1);                 // num_bootstrap_methods
            body.writeShort(bootstrapHandle);   // bootstrap_method_ref
            body.writeShort(0);                 // num_bootstrap_arguments
        });
        writeAttribute(data, bootstrapMethodsName, bootstrapMethods);
        return out.toByteArray();
    }

    /**
     * A {@code module-info} of version 53.0 with the flag {@code ACC_MODULE}, a
     * {@code Module} attribute that requires {@code java.base}, and the two attributes
     * the {@code jar} tool adds: {@code ModulePackages} and {@code ModuleMainClass}.
     */
    private static byte[] moduleInfo() throws IOException {
        Pool pool = new Pool();
        int thisClass = pool.clazz(pool.utf8("module-info"));
        int module = pool.module(pool.utf8("corpus.module"));
        int javaBase = pool.module(pool.utf8("java.base"));
        int pkg = pool.packageEntry(pool.utf8("corpus/pkg"));
        int mainClass = pool.clazz(pool.utf8("corpus/Main"));
        int moduleName = pool.utf8("Module");
        int modulePackagesName = pool.utf8("ModulePackages");
        int moduleMainClassName = pool.utf8("ModuleMainClass");

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DataOutputStream data = new DataOutputStream(out);
        data.writeInt(0xCAFEBABE);
        data.writeShort(0);
        data.writeShort(53);                    // major_version: Module and friends need 53.0
        pool.write(data);
        data.writeShort(0x8000);                // ACC_MODULE
        data.writeShort(thisClass);
        data.writeShort(0);                     // super_class
        data.writeShort(0);                     // interfaces_count
        data.writeShort(0);                     // fields_count
        data.writeShort(0);                     // methods_count
        data.writeShort(3);                     // attributes_count
        byte[] moduleAttribute = bytes(body -> {
            body.writeShort(module);            // module_name_index
            body.writeShort(0);                 // module_flags
            body.writeShort(0);                 // module_version_index
            body.writeShort(1);                 // requires_count
            body.writeShort(javaBase);          // requires_index: java.base
            body.writeShort(0);                 // requires_flags: no ACC_STATIC_PHASE
            body.writeShort(0);                 // requires_version_index
            body.writeShort(0);                 // exports_count
            body.writeShort(0);                 // opens_count
            body.writeShort(0);                 // uses_count
            body.writeShort(0);                 // provides_count
        });
        writeAttribute(data, moduleName, moduleAttribute);
        byte[] modulePackages = bytes(body -> {
            body.writeShort(1);                 // package_count
            body.writeShort(pkg);
        });
        writeAttribute(data, modulePackagesName, modulePackages);
        byte[] moduleMainClass = bytes(body -> body.writeShort(mainClass));
        writeAttribute(data, moduleMainClassName, moduleMainClass);
        return out.toByteArray();
    }

    /** A {@code Code} attribute with the given {@code code[]}, an empty exception table and no sub-attributes. */
    private static void writeCodeAttribute(DataOutputStream data, int nameIndex, int maxStack, int maxLocals,
                                           byte[] code) throws IOException {
        byte[] info = bytes(body -> {
            body.writeShort(maxStack);
            body.writeShort(maxLocals);
            body.writeInt(code.length);
            body.write(code);
            body.writeShort(0);                 // exception_table_length
            body.writeShort(0);                 // attributes_count
        });
        writeAttribute(data, nameIndex, info);
    }

    private static void writeAttribute(DataOutputStream data, int nameIndex, byte[] info) throws IOException {
        data.writeShort(nameIndex);
        data.writeInt(info.length);
        data.write(info);
    }

    private static byte[] bytes(Body body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            body.write(new DataOutputStream(out));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    private interface Body {
        void write(DataOutputStream data) throws IOException;
    }

    /** The constant pool of a synthesized file: one list of entries, indexed from 1. */
    private static final class Pool {
        private final List<byte[]> entries = new java.util.ArrayList<byte[]>();

        int utf8(String value) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            return add(body -> {
                body.writeByte(1);
                body.writeShort(bytes.length);
                body.write(bytes);
            });
        }

        int clazz(int nameIndex) {
            return add(body -> {
                body.writeByte(7);
                body.writeShort(nameIndex);
            });
        }

        int reference(int tag, int classIndex, int nameAndTypeIndex) {
            return add(body -> {
                body.writeByte(tag);
                body.writeShort(classIndex);
                body.writeShort(nameAndTypeIndex);
            });
        }

        int nameAndType(int nameIndex, int descriptorIndex) {
            return add(body -> {
                body.writeByte(12);
                body.writeShort(nameIndex);
                body.writeShort(descriptorIndex);
            });
        }

        int methodHandle(int referenceKind, int referenceIndex) {
            return add(body -> {
                body.writeByte(15);
                body.writeByte(referenceKind);
                body.writeShort(referenceIndex);
            });
        }

        int dynamic(int bootstrapMethodAttrIndex, int nameAndTypeIndex) {
            return add(body -> {
                body.writeByte(17);
                body.writeShort(bootstrapMethodAttrIndex);
                body.writeShort(nameAndTypeIndex);
            });
        }

        int module(int nameIndex) {
            return add(body -> {
                body.writeByte(19);
                body.writeShort(nameIndex);
            });
        }

        int packageEntry(int nameIndex) {
            return add(body -> {
                body.writeByte(20);
                body.writeShort(nameIndex);
            });
        }

        private int add(Body body) {
            entries.add(bytes(body));
            return entries.size();
        }

        void write(DataOutputStream data) throws IOException {
            data.writeShort(entries.size() + 1);    // constant_pool_count
            for (byte[] entry : entries) {
                data.write(entry);
            }
        }
    }
}
