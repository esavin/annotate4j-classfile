package annotate4j.classfile.link;

/**
 * A place in a file of the class space by coordinates that a renaming does not move: the
 * file — its class with the identity of its multi-release version — and the position of
 * the place among the sites of the file. The position is the order of the walk, which
 * depends on the structure of the file and not on the texts of its constant pool, so a
 * renaming that changes texts and indexes leaves it what it was; the address of the place
 * is asked from the linker ({@link Linker#address(SiteRef)}).
 *
 * @param entry the class of the file with the identity of its version: {@code pkg/Cls@base}, {@code pkg/Cls@17}
 * @param site  the position of the place among {@link FileSites#sites()} of the file, from 0
 * @author Eugene Savin
 */
public record SiteRef(String entry, int site) implements Comparable<SiteRef> {

    @Override
    public int compareTo(SiteRef other) {
        throw new UnsupportedOperationException("SiteRef comes with plan task 3.5");
    }

    @Override
    public String toString() {
        throw new UnsupportedOperationException("SiteRef comes with plan task 3.5");
    }
}
