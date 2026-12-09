package annotate4j.classfile.link;

import annotate4j.classfile.space.ClassFileEntry;
import annotate4j.classfile.structure.ClassFile;
import annotate4j.classfile.structure.attribute.CodeAttribute;
import annotate4j.classfile.structure.attribute.UnknownAttribute;
import annotate4j.classfile.structure.constantpool.ConstantPoolItem;
import annotate4j.classfile.structure.constantpool.NameAndTypeInfo;
import annotate4j.classfile.structure.constantpool.StringInfo;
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
 * hold an index into the constant pool and the operands of the instructions — the roles
 * of every {@code CONSTANT_Utf8_info} entry, the consumers of every
 * {@code CONSTANT_NameAndType_info} entry, the uses of every {@code CONSTANT_String_info}
 * entry, and what the linker can not see in the file (plan tasks 3.1 and 3.2). The file is
 * walked once, by the {@link InstanceWalker}; nothing here is looked up again.
 *
 * @author Eugene Savin
 */
public final class FileSites {

    private final ClassFileEntry entry;
    private final List<ReferenceSite> sites;
    private final Map<Integer, Set<SiteKind>> roles;
    private final Map<Integer, List<ReferenceSite>> roleSites;
    private final Map<Integer, List<ReferenceSite>> nameAndTypeConsumers;
    private final Map<Integer, List<ReferenceSite>> stringUses;
    private final List<RenameProblem> problems;

    private FileSites(ClassFileEntry entry, List<ReferenceSite> sites, Map<Integer, Set<SiteKind>> roles,
                      Map<Integer, List<ReferenceSite>> roleSites, Map<Integer, List<ReferenceSite>> nameAndTypeConsumers,
                      Map<Integer, List<ReferenceSite>> stringUses, List<RenameProblem> problems) {
        this.entry = entry;
        this.sites = Collections.unmodifiableList(sites);
        this.roles = frozen(roles);
        this.roleSites = frozen(roleSites);
        this.nameAndTypeConsumers = frozen(nameAndTypeConsumers);
        this.stringUses = frozen(stringUses);
        this.problems = Collections.unmodifiableList(problems);
    }

    /** Walks the class file of the entry. */
    static FileSites of(ClassFileEntry entry) {
        ClassFile model = entry.classFile();
        List<ConstantPoolItem> pool = model.getConstantPoolList();
        ValidationContext context = ValidationContext.of(model);
        List<ReferenceSite> sites = new ArrayList<ReferenceSite>();
        List<RenameProblem> problems = new ArrayList<RenameProblem>();
        InstanceWalker.walk(model, context, new InstanceWalker.Visitor() {
            @Override
            public void entering(Object structure, SiteAddress address) {
                if (structure instanceof CodeAttribute code) {
                    instructions(entry, code, address, sites);
                    if (code.getOperationListError() != null) {
                        // the instructions of the method can not be read: how they use the references of the file is not
                        // known, and a renaming that changes the file, or relies on those uses, is refused (decision D19)
                        problems.add(new RenameProblem(RenameProblem.UNPARSABLE_CODE, RenameProblem.Severity.ERROR,
                                "the code[] of the method can not be decoded: " + code.getOperationListError().getMessage()
                                        + "; whether its instructions use a member of the space can not be told",
                                ReferenceSite.where(entry) + " / " + address.parent().suffix()));
                    }
                } else if (structure instanceof UnknownAttribute unknown) {
                    // the body of an attribute the specification does not define may hold indexes of its own: nothing
                    // of it is read, and whatever names it holds are outside what the renaming can rewrite
                    problems.add(new RenameProblem(RenameProblem.OPAQUE_ATTRIBUTE, RenameProblem.Severity.WARNING,
                            "the attribute «" + context.attributeName(unknown) + "» is not defined by the JVM specification:"
                            + " its " + unknown.getInfo().length + " bytes are kept as they are and may name classes or"
                            + " members the renaming can not rewrite", ReferenceSite.where(entry) + " / " + address.suffix()));
                }
            }

            @Override
            public void site(Object owner, java.lang.reflect.Field field, SiteKind kind, int element, int index,
                             SiteAddress address) {
                sites.add(new ReferenceSite(entry, kind, owner, field.getName(), element, index,
                        ReferenceSite.NO_INSTRUCTION, address));
            }
        });
        // the roles of a Utf8 entry are the kinds of every field that points at it; the consumers of a NameAndType
        // entry and the uses of a String entry are the fields and the operands that lead to it
        Map<Integer, Set<SiteKind>> roles = new TreeMap<Integer, Set<SiteKind>>();
        Map<Integer, List<ReferenceSite>> roleSites = new TreeMap<Integer, List<ReferenceSite>>();
        Map<Integer, List<ReferenceSite>> nameAndTypeConsumers = new TreeMap<Integer, List<ReferenceSite>>();
        Map<Integer, List<ReferenceSite>> stringUses = new TreeMap<Integer, List<ReferenceSite>>();
        for (ReferenceSite site : sites) {
            int index = site.index();
            boolean leadsToPool = index >= 1 && index <= pool.size() && pool.get(index - 1) != null;
            if (site.kind().isUtf8Role() && leadsToPool && pool.get(index - 1) instanceof Utf8Info) {
                roles.computeIfAbsent(index, key -> EnumSet.noneOf(SiteKind.class)).add(site.kind());
                roleSites.computeIfAbsent(index, key -> new ArrayList<ReferenceSite>()).add(site);
            } else if (site.kind() == SiteKind.NAT_INDEX && leadsToPool
                    && pool.get(index - 1) instanceof NameAndTypeInfo) {
                nameAndTypeConsumers.computeIfAbsent(index, key -> new ArrayList<ReferenceSite>()).add(site);
            } else if (site.kind() == SiteKind.CONSTANT_INDEX && leadsToPool
                    && pool.get(index - 1) instanceof StringInfo) {
                stringUses.computeIfAbsent(index, key -> new ArrayList<ReferenceSite>()).add(site);
            }
        }
        return new FileSites(entry, sites, roles, roleSites, nameAndTypeConsumers, stringUses, problems);
    }

    private static <V> Map<Integer, V> frozen(Map<Integer, V> map) {
        Map<Integer, V> frozen = new TreeMap<Integer, V>();
        for (Map.Entry<Integer, V> entry : map.entrySet()) {
            if (entry.getValue() instanceof List<?> list) {
                frozen.put(entry.getKey(), (V) Collections.unmodifiableList(new ArrayList<>(list)));
            } else {
                frozen.put(entry.getKey(), (V) Collections.unmodifiableSet((Set<?>) entry.getValue()));
            }
        }
        return Collections.unmodifiableMap(frozen);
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
        return roles;
    }

    /**
     * The sites that give a {@code CONSTANT_Utf8_info} entry its roles: every field that
     * points at it.
     *
     * @param utf8Index the index of the entry, from 1
     * @return the sites, an immutable list in the order of the file
     */
    public List<ReferenceSite> roleSites(int utf8Index) {
        return orEmpty(roleSites.get(utf8Index));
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
        Set<SiteKind> roles = this.roles.get(utf8Index);
        if (roles == null || roles.isEmpty()) {
            return false;
        }
        for (SiteKind kind : roles) {
            if (!kind.isTypeRole()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether an edit of the text of a {@code CONSTANT_Utf8_info} entry may be made in
     * place: the entry is read as a type, or as the name of a member — and as nothing
     * else — and the file has no opaque attribute. Only such an entry can be rewritten by
     * the grammars of the texts, or renamed as a member: a custom attribute may read the
     * entry too, so in a file that has one the entry is copied and the sites are pointed
     * at the copy.
     *
     * @param utf8Index the index of the entry, from 1
     * @return {@code true} when the entry may be edited in place
     */
    public boolean editableInPlace(int utf8Index) {
        return !hasOpaqueAttributes() && typeOrMemberNameOnly(utf8Index);
    }

    /** Whether the entry has roles and all of them are type roles or the name of a member. */
    private boolean typeOrMemberNameOnly(int utf8Index) {
        Set<SiteKind> roles = this.roles.get(utf8Index);
        if (roles == null || roles.isEmpty()) {
            return false;
        }
        for (SiteKind kind : roles) {
            if (!kind.isTypeRole() && kind != SiteKind.MEMBER_NAME) {
                return false;
            }
        }
        return true;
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
        return orEmpty(nameAndTypeConsumers.get(nameAndTypeIndex));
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
        return orEmpty(stringUses.get(stringIndex));
    }

    /**
     * Whether the file has an attribute the specification does not define: its bytes are
     * kept as they are, and whatever names they hold are outside what the mechanism can
     * rewrite.
     *
     * @return {@code true} when the file has an opaque attribute
     */
    public boolean hasOpaqueAttributes() {
        return problems.stream().anyMatch(problem -> problem.code().equals(RenameProblem.OPAQUE_ATTRIBUTE));
    }

    /**
     * What the linker can not see in the file, with the address of the place: one
     * {@code W-OPAQUE-ATTRIBUTE} for every attribute the specification does not define, and
     * one {@code E-UNPARSABLE-CODE} for every method whose {@code code[]} the model could
     * not decode, at the address of the method. The renaming adds the first kind to its
     * report when it changes a text of the file, and refuses the file for the second.
     *
     * @return the problems, an immutable list in the order of the file
     */
    public List<RenameProblem> problems() {
        return problems;
    }

    private static List<ReferenceSite> orEmpty(List<ReferenceSite> sites) {
        return sites == null ? List.<ReferenceSite>of() : sites;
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
