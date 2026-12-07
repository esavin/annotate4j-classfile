package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.Utf8Info;
import annotate4j.classfile.structure.operation.AnewarrayOperation;
import annotate4j.classfile.structure.operation.CheckcastOperation;
import annotate4j.classfile.structure.operation.GetfieldOperation;
import annotate4j.classfile.structure.operation.GetstaticOperation;
import annotate4j.classfile.structure.operation.InstanceofOperation;
import annotate4j.classfile.structure.operation.InvokeDynamicOperation;
import annotate4j.classfile.structure.operation.InvokeinterfaceOperation;
import annotate4j.classfile.structure.operation.InvokespecialOperation;
import annotate4j.classfile.structure.operation.InvokestaticOperation;
import annotate4j.classfile.structure.operation.InvokevirtualOperation;
import annotate4j.classfile.structure.operation.Ldc2WOperation;
import annotate4j.classfile.structure.operation.LdcOperation;
import annotate4j.classfile.structure.operation.LdcWOperation;
import annotate4j.classfile.structure.operation.MultianewarrayOperation;
import annotate4j.classfile.structure.operation.NewOperation;
import annotate4j.classfile.structure.operation.Operation;
import annotate4j.classfile.structure.operation.OperationList;
import annotate4j.classfile.structure.operation.PutfieldOperation;
import annotate4j.classfile.structure.operation.PutstaticOperation;
import annotate4j.classfile.rename.RenameProblem;
import annotate4j.classfile.validation.ValidationContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What the linker found in one class file: every {@link ReferenceSite} — the fields that
 * hold an index into the constant pool and the operands of the instructions — and, for
 * every {@code CONSTANT_Utf8_info} entry, the roles it is read in (plan tasks 3.1 and
 * 3.2). The file is walked once, by the {@link InstanceWalker}; nothing here is looked up
 * again.
 *
 * @author Eugene Savin
 */
public final class FileSites {

    private final ClassFileEntry entry;
    private final List<ReferenceSite> sites;
    private final Map<Integer, Set<SiteKind>> roles;

    private FileSites(ClassFileEntry entry, List<ReferenceSite> sites, Map<Integer, Set<SiteKind>> roles) {
        this.entry = entry;
        this.sites = Collections.unmodifiableList(sites);
        this.roles = Collections.unmodifiableMap(roles);
    }

    /** Walks the class file of the entry. */
    static FileSites of(ClassFileEntry entry) {
        ClassFile model = entry.classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        ValidationContext context = ValidationContext.of(model);
        List<ReferenceSite> sites = new ArrayList<ReferenceSite>();
        InstanceWalker.walk(model, context, new InstanceWalker.Visitor() {
            @Override
            public void entering(Object structure, SiteAddress address) {
                if (structure instanceof CodeAttribute code) {
                    instructions(entry, code, address, sites);
                }
            }

            @Override
            public void site(Object owner, java.lang.reflect.Field field, SiteKind kind, int element, int index,
                             SiteAddress address) {
                sites.add(new ReferenceSite(entry, kind, owner, field.getName(), element, index,
                        ReferenceSite.NO_INSTRUCTION, address));
            }
        });
        // the roles of a Utf8 entry are the kinds of every field that points at it
        Map<Integer, Set<SiteKind>> roles = new TreeMap<Integer, Set<SiteKind>>();
        for (ReferenceSite site : sites) {
            if (site.kind().isUtf8Role() && site.index() >= 1 && site.index() <= pool.size()
                    && pool.get(site.index() - 1) instanceof Utf8Info) {
                roles.computeIfAbsent(site.index(), key -> EnumSet.noneOf(SiteKind.class)).add(site.kind());
            }
        }
        Map<Integer, Set<SiteKind>> frozen = new TreeMap<Integer, Set<SiteKind>>();
        for (Map.Entry<Integer, Set<SiteKind>> role : roles.entrySet()) {
            frozen.put(role.getKey(), Collections.unmodifiableSet(role.getValue()));
        }
        return new FileSites(entry, sites, frozen);
    }

    /**
     * The class file the sites are in.
     *
     * @return the entry
     */
    public ClassFileEntry entry() {
        return entry;
    }

    /**
     * Every site of the file in a fixed order — the order of the fields of the model, the
     * operands of the instructions of a {@code Code} attribute before the exception table
     * of the attribute. A field the table calls {@link SiteKind#NOT_POOL} is not a site.
     *
     * @return the sites, an immutable list
     */
    public List<ReferenceSite> sites() {
        return sites;
    }

    /**
     * The roles of a {@code CONSTANT_Utf8_info} entry: the kinds of every field that
     * points at it. An entry nothing points at has no roles; an index that is 0, past the
     * end of the pool or not a {@code Utf8} entry has none either.
     *
     * @param utf8Index the index of the entry, from 1
     * @return the roles, an immutable set; empty when nothing reads the entry as a {@code Utf8}
     */
    public Set<SiteKind> roles(int utf8Index) {
        Set<SiteKind> kind = roles.get(utf8Index);
        return kind == null ? Set.<SiteKind>of() : kind;
    }

    /**
     * The roles of every {@code CONSTANT_Utf8_info} entry of the file that anything points
     * at.
     *
     * @return the roles by index of the entry, an immutable map in the order of the indexes
     */
    public Map<Integer, Set<SiteKind>> roles() {
        throw new UnsupportedOperationException("FileSites.roles comes with plan task 3.2");
    }

    /**
     * The sites that give a {@code CONSTANT_Utf8_info} entry its roles: every field that
     * points at it.
     *
     * @param utf8Index the index of the entry, from 1
     * @return the sites, an immutable list in the order of the file
     */
    public List<ReferenceSite> roleSites(int utf8Index) {
        throw new UnsupportedOperationException("FileSites.roleSites comes with plan task 3.2");
    }

    /**
     * Whether a {@code CONSTANT_Utf8_info} entry has type roles — and nothing but type
     * roles: {@link SiteKind#CLASS_NAME}, {@link SiteKind#DESCRIPTOR} or
     * {@link SiteKind#SIGNATURE}. Only such an entry can be rewritten by the grammars of
     * the texts.
     *
     * @param utf8Index the index of the entry, from 1
     * @return {@code true} when the entry has roles and all of them are type roles
     */
    public boolean typeOnly(int utf8Index) {
        throw new UnsupportedOperationException("FileSites.typeOnly comes with plan task 3.2");
    }

    /**
     * Whether an edit of the text of a {@code CONSTANT_Utf8_info} entry may be made in
     * place: the entry has type roles only, and the file has no opaque attribute — a
     * custom attribute may read the entry too, so in a file that has one the entry is
     * copied and the type sites are pointed at the copy.
     *
     * @param utf8Index the index of the entry, from 1
     * @return {@code true} when the entry may be edited in place
     */
    public boolean editableInPlace(int utf8Index) {
        throw new UnsupportedOperationException("FileSites.editableInPlace comes with plan task 3.2");
    }

    /**
     * Every field that points at a {@code CONSTANT_NameAndType_info} entry: the
     * {@code name_and_type_index} of the member references, of the dynamic constants and
     * of the call sites, and the {@code method_index} of an {@code EnclosingMethod}
     * attribute.
     *
     * @param nameAndTypeIndex the index of the entry, from 1
     * @return the consumers, an immutable list in the order of the file; empty for an index that is no entry or that nothing consumes
     */
    public List<ReferenceSite> nameAndTypeConsumers(int nameAndTypeIndex) {
        throw new UnsupportedOperationException("FileSites.nameAndTypeConsumers comes with plan task 3.2");
    }

    /**
     * Every use of a {@code CONSTANT_String_info} entry the model can see: the operand of
     * an {@code ldc} or {@code ldc_w}, the {@code constantvalue_index} of a constant
     * field, an argument of a bootstrap method.
     *
     * @param stringIndex the index of the entry, from 1
     * @return the uses, an immutable list in the order of the file; empty for an index that is no {@code String} entry or that nothing uses
     */
    public List<ReferenceSite> stringUses(int stringIndex) {
        throw new UnsupportedOperationException("FileSites.stringUses comes with plan task 3.2");
    }

    /**
     * Whether the file has an attribute the specification does not define: its bytes are
     * kept as they are, and whatever names they hold are outside what the mechanism can
     * rewrite.
     *
     * @return {@code true} when the file has an opaque attribute
     */
    public boolean hasOpaqueAttributes() {
        throw new UnsupportedOperationException("FileSites.hasOpaqueAttributes comes with plan task 3.2");
    }

    /**
     * What the linker can not see in the file, with the address of the place: one
     * {@code W-OPAQUE-ATTRIBUTE} for every attribute the specification does not define.
     * The renaming adds these problems to its report when it changes a text of the file.
     *
     * @return the problems, an immutable list in the order of the file
     */
    public List<RenameProblem> problems() {
        throw new UnsupportedOperationException("FileSites.problems comes with plan task 3.2");
    }

    /** The operands of the instructions of a code array the model could decode. */
    private static void instructions(ClassFileEntry entry, CodeAttribute code, SiteAddress codeAddress,
                                     List<ReferenceSite> sites) {
        OperationList list = code.getOperationList();
        if (list == null || list.getOperations() == null) {
            return;
        }
        for (Operation operation : list.getOperations()) {
            if (operation == null) {
                continue;
            }
            SiteKind kind = kindOf(operation);
            if (kind == null) {
                continue;
            }
            int index = operation instanceof LdcOperation ldc ? ldc.getIndex() & 0xFF : index(operation) & 0xFFFF;
            SiteAddress address = codeAddress.append(operation, "code[" + operation.getOpcodeOffset() + "]");
            sites.add(new ReferenceSite(entry, kind, operation, "index", ReferenceSite.NO_ELEMENT, index,
                    operation.getOpcodeOffset(), address));
        }
    }

    /** The kind of the operand of an instruction; {@code null} for an instruction without an operand into the pool. */
    private static SiteKind kindOf(Operation operation) {
        if (operation instanceof LdcOperation || operation instanceof LdcWOperation || operation instanceof Ldc2WOperation
                || operation instanceof InvokeDynamicOperation) {
            return SiteKind.CONSTANT_INDEX;
        }
        if (operation instanceof GetstaticOperation || operation instanceof PutstaticOperation
                || operation instanceof GetfieldOperation || operation instanceof PutfieldOperation
                || operation instanceof InvokevirtualOperation || operation instanceof InvokespecialOperation
                || operation instanceof InvokestaticOperation || operation instanceof InvokeinterfaceOperation) {
            return SiteKind.MEMBER_REF_INDEX;
        }
        if (operation instanceof NewOperation || operation instanceof AnewarrayOperation || operation instanceof CheckcastOperation
                || operation instanceof InstanceofOperation || operation instanceof MultianewarrayOperation) {
            return SiteKind.CLASS_INDEX;
        }
        return null;
    }

    /** The operand of an instruction with a {@code u2} index into the pool, in a signed {@code short}. */
    private static short index(Operation operation) {
        if (operation instanceof LdcWOperation ldc) {
            return ldc.getIndex();
        }
        if (operation instanceof Ldc2WOperation ldc) {
            return ldc.getIndex();
        }
        if (operation instanceof GetstaticOperation get) {
            return get.getIndex();
        }
        if (operation instanceof PutstaticOperation put) {
            return put.getIndex();
        }
        if (operation instanceof GetfieldOperation get) {
            return get.getIndex();
        }
        if (operation instanceof PutfieldOperation put) {
            return put.getIndex();
        }
        if (operation instanceof InvokevirtualOperation invoke) {
            return invoke.getIndex();
        }
        if (operation instanceof InvokespecialOperation invoke) {
            return invoke.getIndex();
        }
        if (operation instanceof InvokestaticOperation invoke) {
            return invoke.getIndex();
        }
        if (operation instanceof InvokeinterfaceOperation invoke) {
            return invoke.getIndex();
        }
        if (operation instanceof InvokeDynamicOperation invoke) {
            return invoke.getIndex();
        }
        if (operation instanceof NewOperation create) {
            return create.getIndex();
        }
        if (operation instanceof AnewarrayOperation array) {
            return array.getIndex();
        }
        if (operation instanceof CheckcastOperation cast) {
            return cast.getIndex();
        }
        if (operation instanceof InstanceofOperation instance) {
            return instance.getIndex();
        }
        return ((MultianewarrayOperation) operation).getIndex();
    }
}
