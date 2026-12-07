package annotate4j.classfile.link;

/**
 * Where a structure of a class file stands: a node of the path from the {@code ClassFile}
 * to a structure, with the address the validator gives it. The suffix of an address is
 * the path joined with {@code " / "}, in the format of {@code ValidationContext}: the
 * class file is {@code class}, an entry of the constant pool is
 * {@code constant_pool #<i>n</i>}, a field is {@code field #<i>i</i> «name»}, a method is
 * {@code method #<i>i</i> «name» (<i>arguments</i>)}, and what a structure holds is
 * addressed through it — {@code method #3 «pick» (Ljava/lang/String;I) / attribute «Code»
 * / exception_table[0]}, or {@code ... / attribute «Code» / code[12]} for an instruction.
 * <p>
 * The nodes of the constant pool, of the fields and of the methods replace the address of
 * the class file, as in the validator; every other node is appended to the address of its
 * parent. An instruction is a node below the {@code Code} attribute that holds it.
 *
 * @author Eugene Savin
 */
public final class SiteAddress {

    private final SiteAddress parent;
    private final Object structure;
    private final String label;
    private final boolean absolute;

    SiteAddress(Object structure, String label, boolean absolute, SiteAddress parent) {
        this.structure = structure;
        this.label = label;
        this.absolute = absolute;
        this.parent = parent;
    }

    /**
     * The address of a structure the addressed structure holds, appended to this address.
     *
     * @param held     the structure held
     * @param label    what the structure adds to the address, for example {@code attribute «Code»}
     * @return the address of the structure
     */
    SiteAddress append(Object held, String label) {
        return new SiteAddress(held, label, false, this);
    }

    /**
     * The address of a structure that stands for the one it holds: the value of an
     * element of an annotation is an annotation, and the annotation is what is addressed.
     * The node has the address of its parent and the structure it was given.
     *
     * @param held the structure that stands for this one
     * @return the address of the structure, the same as this address
     */
    SiteAddress through(Object held) {
        return new SiteAddress(held, null, false, this);
    }

    /**
     * The address of the class file itself: what a field, a method or an entry of the
     * constant pool replaces.
     *
     * @param held   the structure held by the class file
     * @param label  its whole address, for example {@code method #3 «pick» (I)V}
     * @return the address of the structure
     */
    SiteAddress replace(Object held, String label) {
        return new SiteAddress(held, label, true, this);
    }

    /**
     * The address of the structure that holds this one, or {@code null} for the class file.
     *
     * @return the parent, or {@code null}
     */
    public SiteAddress parent() {
        return parent;
    }

    /**
     * The structure the node addresses: the class file, an entry of the constant pool, a
     * field, a method, an attribute, a row of a table, an annotation, an instruction.
     *
     * @return the structure
     */
    public Object structure() {
        return structure;
    }

    /**
     * What the node adds to the address of its parent, for example {@code attribute «Code»}
     * or {@code code[12]}; the whole address of the class file: {@code class}. A structure
     * that stands for the one it holds has the label of that structure.
     *
     * @return the label of the node
     */
    public String label() {
        return label == null ? parent.label() : label;
    }

    /**
     * The address of the structure in its file, in the format of the validator: the labels
     * of the path from the class file, joined with {@code " / "}.
     *
     * @return the address, for example {@code method #1 «run» ()V / attribute «Code» / code[4]}
     */
    public String suffix() {
        if (label == null) {
            return parent.suffix();             // a structure that stands for the one it holds
        }
        if (absolute || parent == null) {
            return label;
        }
        return parent.suffix() + " / " + label;
    }

    /**
     * The nearest structure of the path — this node or one above it — that is an instance
     * of the class: the {@code Code} attribute of an instruction, the method of a local
     * variable table, the annotation of an element value.
     *
     * @param type a class of the model
     * @return the nearest structure of that class on the path, or {@code null}
     */
    public <T> T enclosing(Class<T> type) {
        for (SiteAddress node = this; node != null; node = node.parent) {
            if (type.isInstance(node.structure)) {
                return type.cast(node.structure);
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return structure.getClass().getSimpleName() + ": " + suffix();
    }
}
