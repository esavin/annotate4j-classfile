package annotate4j.classfile;

import java.io.IOException;

/**
 * Class files with one entry of the constant pool shared by two roles (plan task 1.3). A
 * shared entry is what the renaming mechanism must copy instead of editing in place: an
 * edit in place would change the other role with it. {@code javac} shares an entry only
 * when two constants are the same bytes, so each fixture is compiled from sources that
 * make the two roles coincide, and the builder makes sure of the sharing. The sharing
 * itself is asserted by {@code SharedPoolFixturesTest} from the bytes of the fixture.
 * <p>
 * Signatures for the red tests of plan task 1.3; the bodies come with the green commit.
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
     * — the name its {@code this_class} names — and the value of a string constant.
     *
     * @return the bytes of the class file of {@code pkg/Named}
     * @throws IOException when the sources do not compile
     */
    public static byte[] classNameAndString() throws IOException {
        throw new UnsupportedOperationException();
    }

    /**
     * A class file in which one {@code CONSTANT_Utf8_info} is the descriptor of a field
     * and the value of a string constant.
     *
     * @return the bytes of the class file of {@code pkg/Described}
     * @throws IOException when the sources do not compile
     */
    public static byte[] descriptorAndString() throws IOException {
        throw new UnsupportedOperationException();
    }

    /**
     * A class file in which one {@code CONSTANT_NameAndType_info} is named by a
     * {@code CONSTANT_Methodref_info} and by a {@code CONSTANT_InvokeDynamic_info}.
     *
     * @return the bytes of the class file of {@code pkg/Site}
     * @throws IOException when the sources do not compile
     */
    public static byte[] nameAndTypeOfMemberAndCallSite() throws IOException {
        throw new UnsupportedOperationException();
    }

    /**
     * A class file of a record in which one {@code CONSTANT_String_info} is loaded with
     * {@code ldc} by a method and is an argument of the bootstrap methods of the record.
     *
     * @return the bytes of the class file of {@code pkg/Point}
     * @throws IOException when the sources do not compile
     */
    public static byte[] stringOfLdcAndBootstrapArgument() throws IOException {
        throw new UnsupportedOperationException();
    }
}
