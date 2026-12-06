package annotate4j.classfile.utils;

import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;

/**
 * The bytes of a {@code CONSTANT_Utf8_info} structure are modified UTF-8 (JVMS 25,
 * section 4.4.7): one byte for {@code U+0001..U+007F}, two bytes for {@code U+0000} (as
 * {@code C0 80}) and {@code U+0080..U+07FF}, three bytes for {@code U+0800..U+FFFF}, and six
 * bytes — two surrogate code units of three bytes each — for a supplementary character. The
 * utility decodes them the way a JVM does and replaces a malformed sequence by
 * {@code U+FFFD} instead of failing.
 *
 * @author Eugene Savin
 */
public class ModifiedUtf8Test {

    /**
     * {@code annotate4j.classfile.utils.ModifiedUtf8}, addressed by name: the test was
     * written before the class existed and keeps compiling against the code without it.
     */
    private static final String MODIFIED_UTF8 = "annotate4j.classfile.utils.ModifiedUtf8";

    @Test
    public void testOneByteForU0001ToU007F() throws Exception {
        assertDecodes(new byte[]{}, "");
        assertDecodes(new byte[]{0x41, 0x42, 0x7F}, "AB\u007F");
        assertDecodes(new byte[]{0x01}, "\u0001");
    }

    @Test
    public void testOneByteForTheNullCharacterIsReadAsTheNullCharacter() throws Exception {
        // the specification forbids a zero byte in a well-formed constant; a decoder does not
        // reject it (the same as java.io.DataInput.readUTF)
        assertDecodes(new byte[]{0x61, 0x00, 0x62}, "a\u0000b");
    }

    @Test
    public void testTwoBytesForTheNullCharacter() throws Exception {
        assertDecodes(new byte[]{(byte) 0xC0, (byte) 0x80}, "\u0000");
        assertDecodes(new byte[]{0x61, (byte) 0xC0, (byte) 0x80, 0x62}, "a\u0000b");
    }

    @Test
    public void testTwoBytesForU0080ToU07FF() throws Exception {
        assertDecodes(new byte[]{(byte) 0xC2, (byte) 0x80}, "\u0080");
        assertDecodes(new byte[]{(byte) 0xC3, (byte) 0xA9}, "\u00E9");
        assertDecodes(new byte[]{(byte) 0xD0, (byte) 0xB6}, "\u0436");
        assertDecodes(new byte[]{(byte) 0xDF, (byte) 0xBF}, "\u07FF");
    }

    @Test
    public void testThreeBytesForU0800ToUFFFF() throws Exception {
        assertDecodes(new byte[]{(byte) 0xE0, (byte) 0xA0, (byte) 0x80}, "\u0800");
        assertDecodes(new byte[]{(byte) 0xE4, (byte) 0xBD, (byte) 0xA0}, "\u4F60");
        assertDecodes(new byte[]{(byte) 0xEF, (byte) 0xBF, (byte) 0xBF}, "\uFFFF");
    }

    @Test
    public void testSixBytesForASupplementaryCharacter() throws Exception {
        // U+1D11E: the surrogate code units D834 and DD1E, three bytes each
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0xB4, (byte) 0xED, (byte) 0xB4, (byte) 0x9E},
                "\uD834\uDD1E");
        // the example of the plan: a, U+0000, b, U+1F600, c, U+0436 — six code points, seven chars
        assertDecodes(new byte[]{0x61, (byte) 0xC0, (byte) 0x80, 0x62, (byte) 0xED, (byte) 0xA0, (byte) 0xBD,
                (byte) 0xED, (byte) 0xB8, (byte) 0x80, 0x63, (byte) 0xD0, (byte) 0xB6}, "a\u0000b\uD83D\uDE00c\u0436");
    }

    @Test
    public void testTheBytesOfTheJdkItselfAreDecodedToTheOriginalString() throws Exception {
        // DataOutput.writeUTF writes exactly this format: an oracle independent of the model
        for (String value : new String[]{"", "a", "\u007F", "\u0000", "\u0080", "\u07FF", "\u0800", "\uFFFF", "\u00E9",
                "\u0436", "\u043F\u043E\u041B\u0435\uD83D\uDD4F", "\u65E5\u672C\u8A9E", "\uD83D\uDE00",
                "\uD834\uDD1E", "a\u0000b\uD83D\uDE00c\u0436", "\u0000\u0000", "\uD83D\uDE00\uD83D\uDE00",
                "a\u0000\u0080\u0800\uD83D\uDE00\uFFFFz"}) {
            Assert.assertEquals(decode(jdkBytes(value)), value, "the bytes the JDK writes for " + describe(value));
        }
    }

    @Test
    public void testATruncatedSequenceIsReplaced() throws Exception {
        assertDecodes(new byte[]{0x61, (byte) 0xC3}, "a\uFFFD");
        assertDecodes(new byte[]{0x61, (byte) 0xE4}, "a\uFFFD");
        assertDecodes(new byte[]{0x61, (byte) 0xE4, (byte) 0xBD}, "a\uFFFD");
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0xBD, (byte) 0xED, (byte) 0xB8},
                "\uFFFD\uFFFD");    // the high surrogate, then the truncated low one
    }

    @Test
    public void testAnIllegalContinuationByteEndsTheSequenceAndIsDecodedOnItsOwn() throws Exception {
        assertDecodes(new byte[]{(byte) 0xC3, 0x41}, "\uFFFDA");
        assertDecodes(new byte[]{(byte) 0xE4, (byte) 0xBD, 0x41}, "\uFFFDA");
        assertDecodes(new byte[]{(byte) 0xE4, 0x41, (byte) 0xA0}, "\uFFFDA\uFFFD");
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0xBD, 0x41}, "\uFFFDA");
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0xBD, (byte) 0xED, 0x41}, "\uFFFD\uFFFDA");
    }

    @Test
    public void testAnIsolatedSurrogateHalfIsReplaced() throws Exception {
        // the code units of U+1F600, each without its pair
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0xBD}, "\uFFFD");
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xB8, (byte) 0x80}, "\uFFFD");
        // a high surrogate followed by a character that is no low surrogate
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0xBD, (byte) 0xE4, (byte) 0xBD, (byte) 0xA0},
                "\uFFFD\u4F60");
        // two high surrogates
        assertDecodes(new byte[]{(byte) 0xED, (byte) 0xA0, (byte) 0xBD, (byte) 0xED, (byte) 0xA0, (byte) 0xBD},
                "\uFFFD\uFFFD");
    }

    @Test
    public void testAnOverlongFormOtherThanC080IsReplaced() throws Exception {
        assertDecodes(new byte[]{(byte) 0xC0, (byte) 0x81}, "\uFFFD");    // U+0001 in two bytes
        assertDecodes(new byte[]{(byte) 0xC1, (byte) 0xBF}, "\uFFFD");    // U+007F in two bytes
        assertDecodes(new byte[]{(byte) 0xE0, (byte) 0x80, (byte) 0x80}, "\uFFFD");    // U+0000 in three bytes
        assertDecodes(new byte[]{(byte) 0xE0, (byte) 0x9F, (byte) 0xBF}, "\uFFFD");    // U+07FF in three bytes
    }

    @Test
    public void testTheFourByteFormAndAStrayByteAreReplaced() throws Exception {
        // the standard UTF-8 for U+1F600: the JVM does not recognize the four-byte form
        assertDecodes(new byte[]{(byte) 0xF0, (byte) 0x9F, (byte) 0x98, (byte) 0x80}, "\uFFFD\uFFFD\uFFFD\uFFFD");
        assertDecodes(new byte[]{(byte) 0x80}, "\uFFFD");                 // a continuation byte without a lead byte
        assertDecodes(new byte[]{(byte) 0xFF, (byte) 0xFE}, "\uFFFD\uFFFD");
    }

    @Test
    public void testTheTextAfterAMalformedSequenceIsDecoded() throws Exception {
        assertDecodes(new byte[]{(byte) 0xC3, 0x61, (byte) 0xC0, (byte) 0x80, 0x62, (byte) 0xF0, 0x63},
                "\uFFFDa\u0000b\uFFFDc");
    }

    private static void assertDecodes(byte[] bytes, String expected) throws Exception {
        Assert.assertEquals(decode(bytes), expected, "the bytes " + hex(bytes));
    }

    private static String decode(byte[] bytes) throws Exception {
        return (String) modifiedUtf8().getMethod("decode", byte[].class).invoke(null, (Object) bytes);
    }

    private static Class<?> modifiedUtf8() {
        try {
            return Class.forName(MODIFIED_UTF8);
        } catch (ClassNotFoundException e) {
            Assert.fail("the bytes of a CONSTANT_Utf8_info structure must be decoded as modified UTF-8 by "
                    + MODIFIED_UTF8 + " (JVMS 25, section 4.4.7)");
            return null;
        }
    }

    /** The bytes the JDK itself writes for {@code value} in this format: {@code DataOutput.writeUTF} without its two length bytes. */
    private static byte[] jdkBytes(String value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DataOutputStream(out).writeUTF(value);
        return Arrays.copyOfRange(out.toByteArray(), 2, out.size());
    }

    private static String hex(byte[] bytes) {
        StringBuilder builder = new StringBuilder("[");
        for (byte b : bytes) {
            hex(builder, b & 0xFF, 2).append(' ');
        }
        return builder.append(']').toString();
    }

    private static String describe(String value) {
        StringBuilder builder = new StringBuilder("\"");
        value.codePoints().forEach(cp -> hex(builder.append("U+"), cp, 4).append(' '));
        return builder.append('"').toString();
    }

    /** Appends {@code number} to {@code builder} as uppercase hexadecimal digits, at least {@code width} of them. */
    private static StringBuilder hex(StringBuilder builder, int number, int width) {
        String digits = Integer.toHexString(number).toUpperCase(java.util.Locale.ROOT);
        for (int i = digits.length(); i < width; i++) {
            builder.append('0');
        }
        return builder.append(digits);
    }
}
