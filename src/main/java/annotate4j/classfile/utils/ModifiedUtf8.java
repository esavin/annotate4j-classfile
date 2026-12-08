package annotate4j.classfile.utils;

import java.util.Objects;

/**
 * Decodes and encodes the bytes of a {@code CONSTANT_Utf8_info} structure. The class file
 * format stores its strings in modified UTF-8 (the JVM specification, section 4.4.7), which
 * differs from the standard UTF-8 in two points: the null character {@code U+0000} is
 * written as the two bytes {@code C0 80}, and a supplementary character (above
 * {@code U+FFFF}) as the two surrogate code units of its UTF-16 form, three bytes each — six
 * bytes in total. Only the one-, two- and three-byte forms exist; the four-byte form of the
 * standard UTF-8 is not recognized.
 * <pre>
 *     bytes                         code points
 *     0xxxxxxx                      U+0001..U+007F
 *     110xxxxx 10xxxxxx             U+0000 ({@code C0 80} only), U+0080..U+07FF
 *     1110xxxx 10xxxxxx 10xxxxxx    U+0800..U+FFFF; a surrogate code unit, in pairs
 * </pre>
 * A sequence that is not well formed never breaks the decoding: a truncated multibyte
 * sequence, a continuation byte in the wrong place, a surrogate code unit without its pair,
 * an overlong form other than {@code C0 80}, a byte of the four-byte form — every largest
 * unusable part of it becomes {@code U+FFFD}, the replacement character, and the byte that
 * broke the sequence is decoded as the start of the next one. Whether a constant is
 * well-formed is for a validator to report; the raw bytes are what the file is written back
 * from.
 *
 * @author Eugene Savin
 */
public final class ModifiedUtf8 {

    /** What a malformed sequence decodes to. */
    private static final char REPLACEMENT = '\uFFFD';

    /** The most bytes a {@code CONSTANT_Utf8_info} structure holds: its {@code length} is a u2. */
    private static final int MAX_BYTES = 0xFFFF;

    private ModifiedUtf8() {
    }

    /**
     * Decodes the bytes of a {@code CONSTANT_Utf8_info} structure into the string they
     * stand for.
     *
     * @param bytes the {@code bytes} item of the structure, in the order of the file
     * @return the string; empty for no bytes, never {@code null}
     */
    public static String decode(byte[] bytes) {
        // a decoded string is never longer than its bytes: six bytes give two chars, every
        // shorter sequence one
        char[] chars = new char[bytes.length];
        int count = 0;
        int index = 0;
        while (index < bytes.length) {
            int first = bytes[index] & 0xFF;
            if (first <= 0x7F) {
                // 0xxxxxxx: one byte
                chars[count++] = (char) first;
                index++;
            } else if ((first & 0xE0) == 0xC0) {
                // 110xxxxx 10xxxxxx: two bytes
                int second = continuation(bytes, index + 1);
                if (second < 0) {
                    chars[count++] = REPLACEMENT;    // truncated, or the next byte continues nothing
                    index++;
                } else if (first < 0xC2 && !(first == 0xC0 && second == 0)) {
                    chars[count++] = REPLACEMENT;    // overlong: C0 80, the null character, is the only legal one
                    index += 2;
                } else {
                    chars[count++] = (char) (((first & 0x1F) << 6) | second);
                    index += 2;
                }
            } else if ((first & 0xF0) == 0xE0) {
                // 1110xxxx 10xxxxxx 10xxxxxx: three bytes
                int second = continuation(bytes, index + 1);
                int third = second < 0 ? -1 : continuation(bytes, index + 2);
                if (second < 0 || third < 0) {
                    chars[count++] = REPLACEMENT;    // truncated, or a continuation byte is missing
                    index += second < 0 ? 1 : 2;
                } else {
                    char c = (char) (((first & 0x0F) << 12) | (second << 6) | third);
                    if (Character.isHighSurrogate(c)) {
                        // the first half of a supplementary character: six bytes together with the low half
                        char low = lowSurrogateAfter(bytes, index + 3);
                        if (low == 0) {
                            chars[count++] = REPLACEMENT;    // a surrogate code unit without its pair
                            index += 3;
                        } else {
                            chars[count++] = c;
                            chars[count++] = low;
                            index += 6;
                        }
                    } else if (Character.isLowSurrogate(c) || c < 0x800) {
                        chars[count++] = REPLACEMENT;    // a low half that nothing introduces, or an overlong form
                        index += 3;
                    } else {
                        chars[count++] = c;
                        index += 3;
                    }
                }
            } else {
                // 10xxxxxx: a continuation byte that no lead byte introduces; 1111xxxx: the
                // four-byte form, which the JVM does not recognize
                chars[count++] = REPLACEMENT;
                index++;
            }
        }
        return new String(chars, 0, count);
    }

    /**
     * The number of bytes the modified UTF-8 of a string takes: the value of the
     * {@code length} item of the {@code CONSTANT_Utf8_info} structure that holds it. A
     * caller that derives a text decides with it whether the structure can hold the text,
     * before {@link #encode} refuses it.
     *
     * @param text the string
     * @return the number of bytes, 0 for an empty string
     * @throws NullPointerException when {@code text} is {@code null}
     */
    public static int byteLength(String text) {
        Objects.requireNonNull(text, "text");
        int length = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            // the null character takes two bytes (C0 80); nothing below U+0800 takes more
            length += c != 0 && c < 0x80 ? 1 : c < 0x800 ? 2 : 3;
        }
        return length;
    }

    /**
     * Encodes a string into the {@code bytes} of a {@code CONSTANT_Utf8_info} structure: the
     * inverse of {@link #decode(byte[])} for every well-formed string, and the bytes that
     * {@code java.io.DataOutputStream.writeUTF} writes, without its two-byte length.
     * <pre>
     *     code points                   bytes
     *     U+0001..U+007F                0xxxxxxx
     *     U+0000, U+0080..U+07FF        110xxxxx 10xxxxxx
     *     U+0800..U+FFFF                1110xxxx 10xxxxxx 10xxxxxx
     *     U+10000..U+10FFFF             six bytes: the two surrogate code units, three each
     * </pre>
     * An isolated surrogate code unit — a string that is not well-formed UTF-16 — is encoded
     * the way {@code writeUTF} encodes it, as three bytes. {@link #decode(byte[])} reads such
     * bytes as {@code U+FFFD}, so for them {@code decode(encode(s))} is not {@code s}.
     *
     * @param text the string to encode
     * @return the bytes, without the two-byte length; empty for an empty string, never {@code null}
     * @throws NullPointerException when {@code text} is {@code null}
     * @throws IllegalArgumentException when the bytes are more than 65 535, the most a
     *         {@code CONSTANT_Utf8_info} structure can hold
     */
    public static byte[] encode(String text) {
        Objects.requireNonNull(text, "text");
        int length = byteLength(text);
        if (length > MAX_BYTES) {
            throw new IllegalArgumentException("the string needs more than " + MAX_BYTES
                    + " bytes in modified UTF-8, the most a CONSTANT_Utf8_info structure can hold"
                    + " (the JVM specification, section 4.4.7)");
        }
        byte[] bytes = new byte[length];
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != 0 && c < 0x80) {
                // 0xxxxxxx: one byte
                bytes[count++] = (byte) c;
            } else if (c < 0x800) {
                // 110xxxxx 10xxxxxx: two bytes — U+0000 as C0 80, and U+0080..U+07FF
                bytes[count++] = (byte) (0xC0 | (c >> 6));
                bytes[count++] = (byte) (0x80 | (c & 0x3F));
            } else {
                // 1110xxxx 10xxxxxx 10xxxxxx: three bytes — U+0800..U+FFFF, and each of the
                // two surrogate code units of a supplementary character
                bytes[count++] = (byte) (0xE0 | (c >> 12));
                bytes[count++] = (byte) (0x80 | ((c >> 6) & 0x3F));
                bytes[count++] = (byte) (0x80 | (c & 0x3F));
            }
        }
        return bytes;
    }

    /**
     * The six bits of the continuation byte at {@code index}, or -1 when there is no byte or
     * the byte is no continuation byte ({@code 10xxxxxx}).
     */
    private static int continuation(byte[] bytes, int index) {
        if (index >= bytes.length || (bytes[index] & 0xC0) != 0x80) {
            return -1;
        }
        return bytes[index] & 0x3F;
    }

    /**
     * The low surrogate code unit that the three bytes at {@code index} encode, or 0 when
     * they encode something else or are not three well-formed bytes.
     */
    private static char lowSurrogateAfter(byte[] bytes, int index) {
        if (index >= bytes.length || (bytes[index] & 0xF0) != 0xE0) {
            return 0;
        }
        int second = continuation(bytes, index + 1);
        int third = second < 0 ? -1 : continuation(bytes, index + 2);
        if (second < 0 || third < 0) {
            return 0;
        }
        char c = (char) (((bytes[index] & 0x0F) << 12) | (second << 6) | third);
        return Character.isLowSurrogate(c) ? c : 0;
    }
}
