package annotate4j.classfile.utils;

import org.testng.Assert;
import org.testng.annotations.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The signatures of plan task 2.3: {@code Signatures} finds the class names of a signature by
 * the grammar of the JVM specification, SE 25, section 4.7.9.1, and rewrites the signature
 * from the same grammar.
 * <ul>
 * <li>A class type signature is read as one binary name: every suffix after a dot is joined
 * with {@code $}, the type arguments are erased — {@code Lpkg/Outer<TT;>.Inner;} names
 * {@code pkg/Outer$Inner};</li>
 * <li>a class type that is renamed is printed in the binary form of its new name with its
 * own type arguments, the type arguments of its outer classes are dropped; when only an
 * outer class is renamed, the class type is printed in the binary form of its unchanged
 * full name, so that the text no longer names the old outer class;</li>
 * <li>a text the grammar does not read is {@code Optional.empty()}, never the text back.</li>
 * </ul>
 *
 * @author Eugene Savin
 */
@Test(groups = "focused")
public class SignaturesTest {

    @Test
    public void testAClassTypeSignatureNamesItsClassAndTheClassesOfItsArguments() {
        Assert.assertEquals(names("Ljava/lang/Object;"), List.of("java/lang/Object"));
        Assert.assertEquals(names("Ljava/util/List<Ljava/lang/String;>;"), List.of("java/util/List", "java/lang/String"));
        Assert.assertEquals(names("Ljava/util/Map<+Ljava/lang/String;-[I>;"), List.of("java/util/Map", "java/lang/String"));
        Assert.assertEquals(names("Ljava/util/List<*>;"), List.of("java/util/List"));
        Assert.assertEquals(names("Ljava/util/Map<Ljava/lang/String;Ljava/util/List<Ljava/util/Map<Ljava/lang/String;Lx/A;>;>;>;"),
                List.of("java/util/Map", "java/lang/String", "java/util/List", "java/util/Map", "java/lang/String", "x/A"));
        Assert.assertEquals(names("Ljava/util/Map$Entry<TK;TV;>;"), List.of("java/util/Map$Entry"));
    }

    @Test
    public void testATypeVariableNamesNoClass() {
        Assert.assertEquals(names("TT;"), List.of());
        Assert.assertEquals(names("[TT;"), List.of());
        Assert.assertEquals(names("[Ljava/util/List<[TT;>;"), List.of("java/util/List"));
        Assert.assertEquals(names("()V"), List.of());
        Assert.assertEquals(names("(I)Z"), List.of());
        Assert.assertEquals(names("<T:Ljava/lang/Object;>()V^TT;"), List.of("java/lang/Object"));
    }

    @Test
    public void testTheNameOfANestedClassJoinsItsSuffixesWithADollar() {
        Assert.assertEquals(names("Lpkg/Outer;"), List.of("pkg/Outer"));
        Assert.assertEquals(names("Lpkg/Outer<TT;>;"), List.of("pkg/Outer"));
        Assert.assertEquals(names("Lpkg/Outer<TT;>.Inner;"), List.of("pkg/Outer$Inner"));
        Assert.assertEquals(names("Lpkg/Outer$Entry.1;"), List.of("pkg/Outer$Entry$1"));
        Assert.assertEquals(names("Lcom/google/common/collect/AbstractBiMap$EntrySet.1;"),
                List.of("com/google/common/collect/AbstractBiMap$EntrySet$1"));
        Assert.assertEquals(names("La/A<TT;>.B<TU;>.C;"), List.of("a/A$B$C"));
        Assert.assertEquals(names("Ljava/util/Map$Entry<Lx/K;Lx/V;>;"), List.of("java/util/Map$Entry", "x/K", "x/V"));
    }

    @Test
    public void testTheClassTypeComesBeforeTheClassesOfItsArguments() {
        // the class type starts at the first character; its arguments stand to the right of it
        Assert.assertEquals(names("Lpkg/Outer<Lo/x/D;>.Inner<Le/y/F;>;"), List.of("pkg/Outer$Inner", "o/x/D", "e/y/F"));
        Assert.assertEquals(names("Ljava/util/function/Function<-Lx/A;+Lx/B;>;"),
                List.of("java/util/function/Function", "x/A", "x/B"));
        Assert.assertEquals(names("Ljava/util/List<+Lpkg/Outer<TT;>.Inner;>;"), List.of("java/util/List", "pkg/Outer$Inner"));
    }

    @Test
    public void testAClassSignatureNamesTheBoundsTheSuperclassAndTheInterfacesInOrder() {
        Assert.assertEquals(names("Ljava/lang/Object;"), List.of("java/lang/Object"));
        Assert.assertEquals(names("<E:Ljava/lang/Object;>Ljava/util/AbstractCollection<TE;>;Ljava/util/List<TE;>;"),
                List.of("java/lang/Object", "java/util/AbstractCollection", "java/util/List"));
        Assert.assertEquals(names("<T:Ljava/lang/Object;:Ljava/io/Serializable;:Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;"),
                List.of("java/lang/Object", "java/io/Serializable", "java/lang/Comparable", "java/lang/Object"));
        Assert.assertEquals(names("<T::Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;"), List.of("java/lang/Comparable", "java/lang/Object"));
        Assert.assertEquals(names("<U:TT;>Ljava/lang/Object;"), List.of("java/lang/Object"));
        Assert.assertEquals(names("Ljava/lang/String;Ljava/lang/Comparable<Ljava/lang/String;>;Ljava/io/Serializable;"),
                List.of("java/lang/String", "java/lang/Comparable", "java/lang/String", "java/io/Serializable"));
    }

    @Test
    public void testAMethodSignatureNamesItsParametersItsResultAndItsThrowsClause() {
        Assert.assertEquals(names("(Ljava/lang/Class<TT;>;)TT;"), List.of("java/lang/Class"));
        Assert.assertEquals(names("<U:Ljava/lang/Object;>(TU;)TU;"), List.of("java/lang/Object"));
        Assert.assertEquals(names("(TT;)V^Lx/E;"), List.of("x/E"));
        Assert.assertEquals(names("(Lx/A;)V^Lx/B<Lx/C;>;"), List.of("x/A", "x/B", "x/C"));
        Assert.assertEquals(names("<T:Ljava/lang/Object;>(TT;[Ljava/lang/String;Ljava/util/List<*>;)TT;^TT;"),
                List.of("java/lang/Object", "java/lang/String", "java/util/List"));
        Assert.assertEquals(names("([Lpkg/Outer<TT;>.Inner;Lx/A;)V^Lx/B;"),
                List.of("pkg/Outer$Inner", "x/A", "x/B"));
        Assert.assertEquals(names("()Lx/A;"), List.of("x/A"));
    }

    @Test
    public void testThePlanGivesTheNamesOfItsExample() {
        Assert.assertEquals(names("Lpkg/Outer;"), List.of("pkg/Outer"));
        Assert.assertEquals(names("Lpkg/Outer<TT;>;"), List.of("pkg/Outer"));
        Assert.assertEquals(names("Lpkg/Outer<TT;>.Inner;"), List.of("pkg/Outer$Inner"));
        Assert.assertEquals(names("Lpkg/Outer$Entry.1;"), List.of("pkg/Outer$Entry$1"));
        Assert.assertEquals(names("<T:Ljava/lang/Object;>(TT;[Ljava/lang/String;Ljava/util/List<*>;)TT;^TT;"),
                List.of("java/lang/Object", "java/lang/String", "java/util/List"));
    }

    @Test
    public void testARenamedClassTypeIsPrintedInTheBinaryFormOfItsNewName() {
        Assert.assertEquals(rewritten("Lpkg/Outer<TT;>.Inner;", rename("pkg/Outer$Inner", "b/In")), "Lb/In;");
        Assert.assertEquals(rewritten("Lpkg/Outer<TT;>.Inner<TU;>;", rename("pkg/Outer$Inner", "b/In")), "Lb/In<TU;>;");
        // the type arguments of the outer class are dropped, the own ones are kept
        Assert.assertEquals(rewritten("Lpkg/Outer<Lo/x/D;>.Inner<Le/y/F;>;", rename("pkg/Outer$Inner", "b/In")),
                "Lb/In<Le/y/F;>;");
        Assert.assertEquals(rewritten("Lpkg/Outer<Lo/x/D;>.Inner<Le/y/F;>;",
                rename("pkg/Outer$Inner", "b/In", "e/y/F", "f/G")), "Lb/In<Lf/G;>;");
        Assert.assertEquals(rewritten("Ljava/util/List<+Lpkg/Outer<TT;>.Inner;>;", rename("pkg/Outer$Inner", "b/In")),
                "Ljava/util/List<+Lb/In;>;");
        Assert.assertEquals(rewritten("La/A<TT;>.B<TU;>.C;", rename("a/A$B$C", "x/C")), "Lx/C;");
    }

    @Test
    public void testARenamedOuterClassPrintsTheClassTypeInTheBinaryFormOfItsUnchangedName() {
        // the inner class keeps its name, but the text must not name the old outer class any more
        Assert.assertEquals(rewritten("Lpkg/Outer<TT;>.Inner;", rename("pkg/Outer", "a/Out")), "Lpkg/Outer$Inner;");
        Assert.assertEquals(rewritten("Lpkg/Outer<TT;>.Inner<TU;>;", rename("pkg/Outer", "a/Out")), "Lpkg/Outer$Inner<TU;>;");
        Assert.assertEquals(rewritten("Lpkg/Outer<Lo/x/D;>.Inner;", rename("pkg/Outer", "a/Out")), "Lpkg/Outer$Inner;");
        Assert.assertEquals(rewritten("La/A<TT;>.B<TU;>.C<TV;>;", rename("a/A", "x/Y")), "La/A$B$C<TV;>;");
        Assert.assertEquals(rewritten("La/A<TT;>.B<TU;>.C<TV;>;", rename("a/A$B", "x/B")), "La/A$B$C<TV;>;");
        Assert.assertEquals(rewritten("Lpkg/Outer$Entry.1;", rename("pkg/Outer$Entry", "x/E")), "Lpkg/Outer$Entry$1;");
        Assert.assertEquals(rewritten("([Lpkg/Outer<TT;>.Inner;)V", rename("pkg/Outer", "a/Out")), "([Lpkg/Outer$Inner;)V");
    }

    @Test
    public void testARenamedTypeArgumentKeepsTheFormOfTheClassType() {
        Assert.assertEquals(rewritten("Lpkg/Outer<Lo/x/D;>.Inner;", rename("o/x/D", "p/E")), "Lpkg/Outer<Lp/E;>.Inner;");
        Assert.assertEquals(rewritten("Lpkg/Outer<Lo/x/D;>.Inner<Le/y/F;>;", rename("o/x/D", "p/E")),
                "Lpkg/Outer<Lp/E;>.Inner<Le/y/F;>;");
        Assert.assertEquals(rewritten("Ljava/util/List<+Lx/A;>;", rename("x/A", "Q")), "Ljava/util/List<+LQ;>;");
        Assert.assertEquals(rewritten("Ljava/util/List<-[Lx/A;>;", rename("x/A", "Q")), "Ljava/util/List<-[LQ;>;");
        Assert.assertEquals(rewritten("Ljava/util/Map<Ljava/lang/String;Lx/A;>;", rename("x/A", "Q")),
                "Ljava/util/Map<Ljava/lang/String;LQ;>;");
        Assert.assertEquals(rewritten("Ljava/util/List<*>;", rename("x/A", "Q")), "Ljava/util/List<*>;");
    }

    @Test
    public void testAMethodSignatureIsRewrittenInEveryPart() {
        Assert.assertEquals(rewritten("<T:Ljava/lang/Object;>(TT;[Ljava/lang/String;Ljava/util/List<*>;)TT;^TT;",
                rename("java/lang/Object", "x/O", "java/lang/String", "x/S", "java/util/List", "x/L")),
                "<T:Lx/O;>(TT;[Lx/S;Lx/L<*>;)TT;^TT;");
        Assert.assertEquals(rewritten("(Lx/A;)V^Lx/B;", rename("x/B", "Q")), "(Lx/A;)V^LQ;");
        Assert.assertEquals(rewritten("<T::Ljava/io/Serializable;:Ljava/lang/Comparable<TT;>;>Ljava/lang/Object;",
                rename("java/lang/Comparable", "x/C")),
                "<T::Ljava/io/Serializable;:Lx/C<TT;>;>Ljava/lang/Object;");
        Assert.assertEquals(rewritten("<E:Ljava/lang/Object;>Ljava/util/AbstractCollection<TE;>;Ljava/util/List<TE;>;",
                rename("java/util/List", "x/L")),
                "<E:Ljava/lang/Object;>Ljava/util/AbstractCollection<TE;>;Lx/L<TE;>;");
        Assert.assertEquals(rewritten("Ljava/util/function/Function<-Lx/A;+Lpkg/Outer<TT;>.Inner;>;",
                rename("pkg/Outer$Inner", "b/In")),
                "Ljava/util/function/Function<-Lx/A;+Lb/In;>;");
        Assert.assertEquals(rewritten("([Lpkg/Outer<Lo/x/D;>.Inner;Lx/A;)V^Lx/B;", rename("o/x/D", "p/E")),
                "([Lpkg/Outer<Lp/E;>.Inner;Lx/A;)V^Lx/B;");
    }

    @Test
    public void testNothingChangedGivesTheOriginalText() {
        for (String signature : new String[]{"Lpkg/Outer<TT;>.Inner;", "<T:Ljava/lang/Object;>(TT;)V^TT;",
                "Ljava/util/Map<Ljava/lang/String;Ljava/util/List<+Lx/A;>;>;", "La/A<TT;>.B<TU;>.C;", "TT;", "()V"}) {
            Assert.assertEquals(rewritten(signature, UnaryOperator.identity()), signature);
            Assert.assertEquals(rewritten(signature, n -> n.equals("no/such/Class") ? "Q" : n), signature);
            Assert.assertEquals(rewritten(signature, n -> n.replace("x/", "x/")), signature, "an equal name is no change");
        }
    }

    @Test
    public void testABrokenSignatureIsNotReadAtAll() {
        for (String broken : new String[]{
                "",                                                   // nothing where a signature should be
                "Ljava/lang/Object", "L;", "L/Outer;", "L.pkg/Outer;", // no ; and an empty identifier
                "Lpkg/Outer.;", "Lpkg/Outer..Inner;", "Lpkg/;",       // a suffix without a name
                "Lpkg/Out:er;", "Lpkg/Out<er;", "Lpkg/Out[er;",      // a forbidden character where the type ends
                "Ljava/util/List<>;", "Ljava/util/List<+>;", "Ljava/util/List<+*>;",
                "Ljava/util/List<+Ljava/lang/String;", "Ljava/util/Map<Ljava/lang/String;>", "Ljava/util/Map<Ljava/lang/String;,>",
                "T", "TT", "[", "[[", "[V", "V",
                "<>Ljava/lang/Object;", "<T:Ljava/lang/Object;", "<T:>", "<T:Ljava/lang/Object;>V", "<T:>V", "<T::>",
                "()", "(TT;", "(I)", "<T:Ljava/lang/Object;>()", "(V)V", "()VI", "()V^", "()V^[",
                "()V^Lx/A;^[", "(TT;)V^Lx/A", "Ljava/lang/Object;;",
                "Ljava/lang/String;Ljava/lang/Object", "Ljava/lang/String;TT;", "Ljava/lang/String;[I",
                "X", "ljava/lang/Object;"}) {
            Assert.assertEquals(Signatures.classNames(broken), Optional.empty(), "classNames of " + quote(broken));
            Assert.assertEquals(Signatures.rewrite(broken, UnaryOperator.identity()), Optional.empty(), "rewrite of " + quote(broken));
        }
    }

    @Test
    public void testTheOperatorReceivesTheFullNameAndThenTheOuterClassesOfTheSuffixForm() {
        List<String> received = new ArrayList<String>();
        rewritten("Lpkg/Outer<TT;>.Inner;", n -> {
            received.add(n);
            return n;
        });
        Assert.assertEquals(received, List.of("pkg/Outer$Inner", "pkg/Outer"));

        received.clear();
        rewritten("Lpkg/Outer$Entry.1;", n -> {
            received.add(n);
            return n;
        });
        Assert.assertEquals(received, List.of("pkg/Outer$Entry$1", "pkg/Outer$Entry"));

        received.clear();
        rewritten("La/A<TT;>.B<TU;>.C;", n -> {
            received.add(n);
            return n;
        });
        Assert.assertEquals(received, List.of("a/A$B$C", "a/A", "a/A$B"));

        // the binary form names one class: nothing of an outer class reaches the operator
        received.clear();
        rewritten("Lpkg/Outer$Inner;", n -> {
            received.add(n);
            return n;
        });
        Assert.assertEquals(received, List.of("pkg/Outer$Inner"));

        received.clear();
        rewritten("<T:Ljava/lang/Object;>(TT;[Ljava/lang/String;Ljava/util/List<*>;)TT;^TT;", n -> {
            received.add(n);
            return n;
        });
        Assert.assertEquals(received, List.of("java/lang/Object", "java/lang/String", "java/util/List"));
    }

    @Test
    public void testTheOperatorMustGiveNamesASignatureCanSpell() {
        Assert.expectThrows(NullPointerException.class, () -> Signatures.rewrite("Lx/A;", n -> null));
        for (String unspellable : new String[]{"", "a.b", "a;b", "a[b", "a<b>", "a:b", "x/", "/x", "x//y"}) {
            Assert.expectThrows("a new name " + quote(unspellable) + " cannot be written in a signature",
                    IllegalArgumentException.class, () -> Signatures.rewrite("Lx/A;", n -> unspellable));
        }
        // a name that is equal to the old one is no change, whatever it is made of: it was read
        Assert.assertEquals(rewritten("Lx/A$1;", n -> n), "Lx/A$1;");
    }

    @Test
    public void testTheNullIsRefused() {
        Assert.expectThrows(NullPointerException.class, () -> Signatures.classNames(null));
        Assert.expectThrows(NullPointerException.class, () -> Signatures.rewrite(null, UnaryOperator.identity()));
        Assert.expectThrows(NullPointerException.class, () -> Signatures.rewrite("Lx/A;", null));
    }

    /** An operator that renames the named classes and leaves every other name as it is. */
    private static UnaryOperator<String> rename(String... oldAndNew) {
        Map<String, String> renames = new HashMap<String, String>();
        for (int i = 0; i < oldAndNew.length; i += 2) {
            renames.put(oldAndNew[i], oldAndNew[i + 1]);
        }
        return name -> renames.getOrDefault(name, name);
    }

    private static List<String> names(String signature) {
        return Signatures.classNames(signature).orElse(null);
    }

    private static String rewritten(String signature, UnaryOperator<String> rename) {
        return Signatures.rewrite(signature, rename).orElse(null);
    }

    private static String quote(String text) {
        return "\"" + text + "\"";
    }
}
