package annotate4j.classfile.handler;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * A class file built byte by byte for the tests: class {@code Test}, version 52.0, with one
 * static method {@code m()V} whose {@code code[]} is given.
 *
 * @author Eugene Savin
 */
final class MinimalClassFile {

    private MinimalClassFile() {
    }

    static byte[] withCode(byte[] code) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(0xCAFEBABE);
        out.writeShort(0);
        out.writeShort(52);
        out.writeShort(8);                                           // constant_pool_count: seven entries
        utf8(out, "Test");                                           // 1
        out.writeByte(7);
        out.writeShort(1);                                           // 2: Class #1
        out.writeByte(7);
        out.writeShort(4);                                           // 3: Class #4
        utf8(out, "java/lang/Object");                               // 4
        utf8(out, "m");                                              // 5
        utf8(out, "()V");                                            // 6
        utf8(out, "Code");                                           // 7
        out.writeShort(0x0021);                                      // access_flags: public super
        out.writeShort(2);                                           // this_class
        out.writeShort(3);                                           // super_class
        out.writeShort(0);                                           // interfaces_count
        out.writeShort(0);                                           // fields_count
        out.writeShort(1);                                           // methods_count
        out.writeShort(0x0008);                                      // access_flags: static
        out.writeShort(5);                                           // name_index: m
        out.writeShort(6);                                           // descriptor_index: ()V
        out.writeShort(1);                                           // attributes_count
        out.writeShort(7);                                           // attribute_name_index: Code
        out.writeInt(12 + code.length);                              // attribute_length
        out.writeShort(1);                                           // max_stack
        out.writeShort(0);                                           // max_locals
        out.writeInt(code.length);                                   // code_length
        out.write(code);
        out.writeShort(0);                                           // exception_table_length
        out.writeShort(0);                                           // attributes_count
        out.writeShort(0);                                           // attributes_count of the class
        out.flush();
        return bytes.toByteArray();
    }

    private static void utf8(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeByte(1);
        out.writeShort(bytes.length);
        out.write(bytes);
    }
}
