package annotate4j.classfile.utils;

import org.testng.Assert;
import org.testng.annotations.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;

/**
 * The encoding of plan task 2.1: {@code ModifiedUtf8.encode} writes the {@code bytes} of a
 * {@code CONSTANT_Utf8_info} structure (JVMS 25, section 4.4.7) — the same bytes
 * {@code java.io.DataOutputStream.writeUTF} writes, without the two-byte length — and refuses
 * a string that needs more than 65 535 of them, the most a {@code u2 length} can say.
 * <ul>
 * <li>10 000 random strings of well-formed UTF-16 — ASCII, {@code U+0000}, the two-byte and
 * the three-byte ranges, Cyrillic, supplementary characters — are encoded exactly as the JDK
 * encodes them, and decode back to the same string;</li>
 * <li>65 535 bytes are accepted and 65 536 are refused, at the boundary with one-byte,
 * two-byte and six-byte characters;</li>
 * <li>an isolated surrogate is encoded like the JDK encodes it; the identity of the decoding
 * is not promised for it, because the decoder replaces a surrogate without its pair by
 * {@code U+FFFD} on purpose.</li>
 * </ul>
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class ModifiedUtf8EncodeTest {

    /** The seed of the random strings: a failure can be reproduced with it. */
    private static final long SEED = 20261207L;

    private static final int STRINGS = 10_000;

    /** The most bytes a {@code CONSTANT_Utf8_info} structure holds. */
    private static final int LONGEST = 0xFFFF;

    @Test
    public void testTheBytesAreThoseOfDataOutputWriteUTF() throws IOException {
        Random random = new Random(SEED);
        for (int i = 0; i < STRINGS; i++) {
            String value = randomString(random);
            // the JDK writes exactly this format: an oracle independent of the model
            Assert.assertEquals(ModifiedUtf8.encode(value), jdkBytes(value),
                    "the bytes of random string " + i + " " + describe(value));
        }
    }

    @Test
    public void testTheEncodingDecodesBackToTheSameString() throws IOException {
        Random random = new Random(SEED);
        for (int i = 0; i < STRINGS; i++) {
            String value = randomString(random);
            Assert.assertEquals(ModifiedUtf8.decode(ModifiedUtf8.encode(value)), value,
                    "random string " + i + " " + describe(value) + " decoded from its own bytes");
        }
    }

    @Test
    public void testTheEmptyStringIsNoBytes() {
        Assert.assertEquals(ModifiedUtf8.encode(""), new byte[0]);
        Assert.assertEquals(ModifiedUtf8.decode(ModifiedUtf8.encode("")), "");
    }

    @Test
    public void testTheLongestConstantIsAcceptedAndOneByteMoreIsRefused() {
        String longest = "a".repeat(LONGEST);
        byte[] bytes = ModifiedUtf8.encode(longest);
        Assert.assertEquals(bytes.length, LONGEST);
        Assert.assertEquals(ModifiedUtf8.decode(bytes), longest);
        assertTooLong("a".repeat(LONGEST + 1));
    }

    @Test
    public void testTheLimitCountsBytesNotCharacters() {
        // the null character is two bytes: 65 533 characters make 65 535 bytes, one more makes 65 536
        String longest = "a".repeat(LONGEST - 2) + "\u0000";
        Assert.assertEquals(ModifiedUtf8.encode(longest).length, LONGEST);
        assertTooLong("a".repeat(LONGEST - 1) + "\u0000");

        // ж is two bytes as well
        String cyrillic = "ж".repeat(32_767) + "a";
        Assert.assertEquals(ModifiedUtf8.encode(cyrillic).length, LONGEST);
        assertTooLong("ж".repeat(32_767) + "ab");

        // a supplementary character is six bytes: 10 921 of them make 65 526 bytes
        String supplementary = "\uD83D\uDE00".repeat(10_921) + "abcdefghi";
        Assert.assertEquals(ModifiedUtf8.encode(supplementary).length, LONGEST);
        assertTooLong("\uD83D\uDE00".repeat(10_921) + "abcdefghij");
    }

    @Test
    public void testAnIsolatedSurrogateIsEncodedLikeTheJdkEncodesIt() throws IOException {
        // not a well-formed string: each half of a supplementary character on its own
        for (String value : new String[]{"\uD800", "\uDC00", "a\uD800", "\uDC00b", "\uD800\uD800",
                "\uDC00\uD800", "a\uDC00\uD800b", "\uDFFF\uDBFF"}) {
            byte[] bytes = ModifiedUtf8.encode(value);
            Assert.assertEquals(bytes, jdkBytes(value), "the bytes of " + describe(value));
            // the decoder makes U+FFFD of every half: decode(encode(s)) is not s here, on purpose
            Assert.assertNotEquals(ModifiedUtf8.decode(bytes), value, "the identity is not promised for " + describe(value));
        }
    }

    @Test
    public void testTheNullStringIsRefused() {
        Assert.expectThrows(NullPointerException.class, () -> ModifiedUtf8.encode(null));
    }

    /**
     * A string of well-formed UTF-16 built from random code points: {@code U+0000} (two bytes),
     * {@code U+0001..U+007F} (one byte), {@code U+0080..U+07FF} (two bytes), Cyrillic and the
     * rest of {@code U+0800..U+FFFF} (three bytes), and supplementary characters (six bytes).
     * A surrogate code point is never generated: appended on its own it would not form a pair.
     */
    private static String randomString(Random random) {
        StringBuilder builder = new StringBuilder();
        int length = random.nextInt(80);
        for (int i = 0; i < length; i++) {
            builder.appendCodePoint(randomCodePoint(random));
        }
        return builder.toString();
    }

    private static int randomCodePoint(Random random) {
        int kind = random.nextInt(6);
        switch (kind) {
            case 0:
                return 0x0000;
            case 1:
                return 0x0001 + random.nextInt(0x7F);
            case 2:
                return 0x0080 + random.nextInt(0x780);
            case 3:
                return 0x0400 + random.nextInt(0x100);        // Cyrillic
            case 4:
                int point = 0x0800 + random.nextInt(0xF800);   // U+0800..U+FFFF, the surrogates left out
                return point < 0xD800 ? point : point + 0x800;
            default:
                return 0x10000 + random.nextInt(0x100000);
        }
    }

    private static void assertTooLong(String value) {
        IllegalArgumentException refused = Assert.expectThrows(IllegalArgumentException.class,
                () -> ModifiedUtf8.encode(value));
        Assert.assertTrue(refused.getMessage().contains("65535"),
                "the message of the refusal must name the limit: " + refused.getMessage());
    }

    /** The bytes the JDK itself writes for {@code value} in this format: {@code DataOutput.writeUTF} without its two length bytes. */
    private static byte[] jdkBytes(String value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new DataOutputStream(out).writeUTF(value);
        return Arrays.copyOfRange(out.toByteArray(), 2, out.size());
    }

    private static String describe(String value) {
        StringBuilder builder = new StringBuilder("\"");
        value.codePoints().forEach(cp -> builder.append("U+").append(Integer.toHexString(cp).toUpperCase(java.util.Locale.ROOT)).append(' '));
        return builder.append('"').toString();
    }
}
