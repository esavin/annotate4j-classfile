package annotate4j.classfile.utils;

import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The descriptors of plan task 2.2: {@code Descriptors} finds the class names of a
 * descriptor by the grammar of the JVM specification, SE 25, section 4.3 — a class type is
 * what stands between {@code L} and {@code;} at the position the grammar gives it — and never
 * by looking for the letter {@code L}. The same position decides whether a text is read at
 * all: a text the grammar does not read is {@code Optional.empty()}, never an empty list
 * with the text back, so that a caller cannot take a broken descriptor for one without
 * classes.
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class DescriptorsTest {

    @Test
    public void testAFieldDescriptorNamesItsClass() {
        Assert.assertEquals(names("Ljava/lang/String;"), List.of("java/lang/String"));
        Assert.assertEquals(names("Lx/Y;"), List.of("x/Y"));
        Assert.assertEquals(rewritten("Lx/Y;", n -> n.equals("x/Y") ? "a/B" : n), "La/B;");
        Assert.assertEquals(rewritten("Ljava/lang/String;", n -> "Q"), "LQ;");
    }

    @Test
    public void testAClassIsNotFoundByLookingForTheLetterL() {
        // the class named is x/La/B; the text holds the four characters "La/B;" of another class, a/B
        Assert.assertEquals(names("Lx/La/B;"), List.of("x/La/B"));
        Assert.assertEquals(rewritten("Lx/La/B;", n -> n.equals("a/B") ? "Q" : n), "Lx/La/B;");
        Assert.assertEquals(rewritten("Lx/La/B;", n -> n.equals("x/La/B") ? "Q" : n), "LQ;");

        // a class type right after a primitive, and one right after another class type
        Assert.assertEquals(names("(IZLx/A;JLx/B;)V"), List.of("x/A", "x/B"));
        Assert.assertEquals(rewritten("(IZLx/A;JLx/B;)V", n -> "Q"), "(IZLQ;JLQ;)V");
    }

    @Test
    public void testAnArrayTypeNamesTheClassOfItsComponent() {
        Assert.assertEquals(names("[[Lx/Y;"), List.of("x/Y"));
        Assert.assertEquals(names("[Ljava/lang/String;"), List.of("java/lang/String"));
        Assert.assertEquals(rewritten("[[Lx/Y;", n -> n.equals("x/Y") ? "a/B" : n), "[[La/B;");
        Assert.assertEquals(names("[I"), List.of());
        Assert.assertEquals(names("[[[[D"), List.of());
        Assert.assertEquals(names("([[Lx/A;[I)[[Lx/B;"), List.of("x/A", "x/B"));
    }

    @Test
    public void testAMethodDescriptorNamesItsParameterAndReturnClassesInOrder() {
        String descriptor = "(ILx/A;[[Lx/B;)Lx/C;";
        Assert.assertEquals(names(descriptor), List.of("x/A", "x/B", "x/C"));
        Assert.assertEquals(rewritten(descriptor, n -> n.replace("x/", "y/")), "(ILy/A;[[Ly/B;)Ly/C;");
        Assert.assertEquals(rewritten(descriptor, n -> n.equals("x/B") ? "Q" : n), "(ILx/A;[[LQ;)Lx/C;");
        Assert.assertEquals(rewritten(descriptor, n -> n.equals("x/C") ? "Q" : n), "(ILx/A;[[Lx/B;)LQ;");
        Assert.assertEquals(names("()V"), List.of());
        Assert.assertEquals(names("(BCDFIJSZ)V"), List.of());
        Assert.assertEquals(names("()Ljava/lang/Object;"), List.of("java/lang/Object"));
    }

    @Test
    public void testTheReturnDescriptorOfAClassLiteralIsRead() {
        // ClassInfoIndex.classInfoIndex: the return descriptor of the class literal of an annotation
        Assert.assertEquals(names("V"), List.of());
        Assert.assertEquals(rewritten("V", UnaryOperator.identity()), "V");
        Assert.assertEquals(names("[Lx/Y;"), List.of("x/Y"));
        Assert.assertEquals(names("[[Lx/Y;"), List.of("x/Y"));
        Assert.assertEquals(rewritten("[[Lx/Y;", n -> n.equals("x/Y") ? "a/B" : n), "[[La/B;");
        Assert.assertEquals(names("Z"), List.of());
    }

    @Test
    public void testADescriptorWithoutClassesIsAnEmptyListAndTheSameText() {
        for (String descriptor : new String[]{"IJ", "I", "V", "()V", "(IJ)V", "(BCDFIJSZ)V", "[[J"}) {
            Assert.assertEquals(names(descriptor), List.of(), descriptor);
            Assert.assertEquals(rewritten(descriptor, UnaryOperator.identity()), descriptor);
            Assert.assertEquals(rewritten(descriptor, n -> "Q"), descriptor, "no class to rename in " + descriptor);
        }
    }

    @Test
    public void testABrokenDescriptorIsNotReadAtAll() {
        for (String broken : new String[]{
                "",                                   // nothing where a descriptor should be
                "L", "Lx", "Lx/",                     // L without ;
                "L;", "L/x;", "Lx/;", "Lx//y;",       // an empty identifier of the binary name
                "Lx/y.Z;", "Lx[y;",                   // . and [ in a binary name (sections 4.2.1, 4.2.2)
                "X", "l", "x", "java/lang/String",    // unknown characters
                "[", "[[", "[Lx/Y", "[V",             // an array without a field type behind it
                "()", "(I)", "(I", "(I)V)",           // no return descriptor, or a parenthesis too many
                "(I)V ", "(I)VI", "(V)V",             // trailing text, and V where a field type stands
                "I)", "VI", "IJL"}) {                 // a parenthesis too early, V, and L without ;
            Assert.assertEquals(Descriptors.classNames(broken), Optional.empty(), "classNames of " + quote(broken));
            Assert.assertEquals(Descriptors.rewrite(broken, UnaryOperator.identity()), Optional.empty(), "rewrite of " + quote(broken));
        }
    }

    @Test
    public void testTheNamesKeepTheirOrderAndTheirRepetitions() {
        Assert.assertEquals(names("(Lx/A;Lx/B;Lx/A;)Lx/A;"), List.of("x/A", "x/B", "x/A", "x/A"));
        Assert.assertEquals(rewritten("(Lx/A;Lx/B;Lx/A;)Lx/A;", n -> n.equals("x/A") ? "Q" : n), "(LQ;Lx/B;LQ;)LQ;");
    }

    @Test
    public void testNothingChangedGivesTheOriginalText() {
        String descriptor = "(ILx/A;[[Lx/B;)Lx/C;";
        Assert.assertEquals(rewritten(descriptor, UnaryOperator.identity()), descriptor);
        Assert.assertEquals(rewritten(descriptor, n -> n.equals("no/such/Class") ? "Q" : n), descriptor);
        Assert.assertEquals(rewritten(descriptor, n -> new String(n)), descriptor, "an equal name is no change");
    }

    @Test
    public void testTheOperatorReceivesBinaryNamesAndMustGiveOnesThatCanBeWritten() {
        List<String> received = new java.util.ArrayList<String>();
        rewritten("(Lx/A;I)Lx/B;", n -> {
            received.add(n);
            return n;
        });
        Assert.assertEquals(received, List.of("x/A", "x/B"));

        Assert.expectThrows(NullPointerException.class, () -> Descriptors.rewrite("Lx/A;", n -> null));
        for (String unspellable : new String[]{"", "a;b", "a.b", "a[b", "x/", "/x", "x//y"}) {
            Assert.expectThrows("a new name " + quote(unspellable) + " cannot be written between L and ;",
                    IllegalArgumentException.class, () -> Descriptors.rewrite("Lx/A;", n -> unspellable));
        }
    }

    @Test
    public void testAMemberClassIsANameOfItsOwn() {
        // x/Outer$1 is another class than x/Outer: a name is whole, a prefix of it is nothing
        Assert.assertEquals(rewritten("Lx/Outer$1;", n -> n.equals("x/Outer") ? "Q" : n), "Lx/Outer$1;");
        Assert.assertEquals(rewritten("Lx/Outer$Inner;", n -> n.equals("x/Outer$Inner") ? "Q$R" : n), "LQ$R;");
        Assert.assertEquals(names("(Lx/Outer$1;Lx/Outer;)V"), List.of("x/Outer$1", "x/Outer"));
    }

    @Test
    public void testEveryCharacterOfTheUnicodeCodespaceIsANameCharacter() {
        Assert.assertEquals(names("Lru/Пример$Внутренний;"), List.of("ru/Пример$Внутренний"));
        Assert.assertEquals(names("L日本/語;"), List.of("日本/語"));
        Assert.assertEquals(rewritten("Lru/Пример;", n -> n.equals("ru/Пример") ? "a/😀" : n), "La/\uD83D\uDE00;");
        Assert.assertEquals(names("La/\uD83D\uDE00;"), List.of("a/\uD83D\uDE00"));
    }

    @Test
    public void testTheNullIsRefused() {
        Assert.expectThrows(NullPointerException.class, () -> Descriptors.classNames(null));
        Assert.expectThrows(NullPointerException.class, () -> Descriptors.rewrite(null, UnaryOperator.identity()));
        Assert.expectThrows(NullPointerException.class, () -> Descriptors.rewrite("Lx/A;", null));
    }

    private static List<String> names(String descriptor) {
        return Descriptors.classNames(descriptor).orElse(null);
    }

    private static String rewritten(String descriptor, UnaryOperator<String> rename) {
        return Descriptors.rewrite(descriptor, rename).orElse(null);
    }

    private static String quote(String text) {
        return "\"" + text + "\"";
    }
}
