package annotate4j.classfile.link;

/**
 * A place in a file of the class space by coordinates that a renaming does not move: the
 * file — its position among the files of the space and its class with the identity of its
 * multi-release version — and the number of the place among the sites of the file. The
 * number of a site follows the order of the walk, which depends on the structure of the
 * file and not on the texts of its constant pool, so a renaming that changes texts and
 * indexes leaves it what it was. The sites of the entries of the constant pool are the
 * first sites of a file and keep their numbers; a site after them is numbered down from
 * the largest {@code int}, so that entries the renaming adds to the end of the pool move
 * no site of the file; the numbers keep the order of the walk. The address of the place
 * is asked from the linker ({@link Linker#address(SiteRef)}). A site comes before
 * another when its file comes first in the space, and within a file when its number is
 * lower.
 *
 * @param file   the position of the file among {@link Linker#files()}, from 0
 * @param entry  the class of the file with the identity of its version: {@code pkg/Cls@base}, {@code pkg/Cls@17}
 * @param site   the number of the place among the sites of the file: its position among the sites of the pool
 *               entries, from 0, or {@code Integer.MAX_VALUE} minus its distance from the first site after the pool
 * @author Eugene Savin
 */
public record SiteRef(int file, String entry, int site) implements Comparable<SiteRef> {

    @Override
    public int compareTo(SiteRef other) {
        int compared = Integer.compare(file, other.file);
        return compared != 0 ? compared : Integer.compare(site, other.site);
    }

    @Override
    public String toString() {
        return entry + " site " + site;
    }
}
