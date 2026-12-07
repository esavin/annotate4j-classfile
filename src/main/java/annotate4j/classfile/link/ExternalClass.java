package annotate4j.classfile.link;

import java.util.List;
import java.util.Optional;

/**
 * A class or an interface outside the class space, as the {@link ExternalDeclarationProvider}
 * read it: its flags, its superclass and its interfaces — the binary names — and its
 * declared members, fields, methods and constructors (plan task 3.3). An array type is a
 * class too: its superclass is {@code java/lang/Object}, its interfaces are
 * {@code java/lang/Cloneable} and {@code java.io/Serializable}, and it declares no member.
 *
 * @param name          the binary name; the descriptor of the type for an array
 * @param accessFlags   the {@code access_flags} of the class or interface
 * @param interfaceType whether it is an interface
 * @param array         whether it is an array type
 * @param superclass    the binary name of the superclass, or {@code null} for {@code java.lang/Object},
 *                      for an interface and for a primitive
 * @param interfaces    the binary names of the direct interfaces
 * @param members       the fields, the methods and the constructors
 * @author Eugene Savin
 */
public record ExternalClass(String name, int accessFlags, boolean interfaceType, boolean array, String superclass,
                            List<String> interfaces, List<ExternalMember> members) {

    /**
     * The member declared with exactly that name and descriptor.
     *
     * @param memberName       the name
     * @param memberDescriptor the descriptor
     * @return the member, or empty when the class does not declare it
     */
    public Optional<ExternalMember> member(String memberName, String memberDescriptor) {
        for (ExternalMember member : members) {
            if (member.name().equals(memberName) && member.descriptor().equals(memberDescriptor)) {
                return Optional.of(member);
            }
        }
        return Optional.empty();
    }

    /**
     * The signature-polymorphic method declared under that name, whatever the descriptor a
     * reference spells: a reference to {@code MethodHandle.invokeExact} resolves to the one
     * declaration whatever its descriptor.
     *
     * @param methodName the name
     * @return the method, or empty when the class declares no signature-polymorphic method of that name
     */
    public Optional<ExternalMember> polymorphic(String methodName) {
        for (ExternalMember member : members) {
            if (member.signaturePolymorphic() && member.name().equals(methodName)) {
                return Optional.of(member);
            }
        }
        return Optional.empty();
    }

    /**
     * Whether the class declares a member with exactly that name and descriptor.
     *
     * @param memberName       the name
     * @param memberDescriptor the descriptor
     * @return {@code true} when the member is declared here
     */
    public boolean declares(String memberName, String memberDescriptor) {
        return member(memberName, memberDescriptor).isPresent();
    }

    /**
     * Whether the class has the given flag or flags set.
     *
     * @param flag the flag or flags
     * @return {@code true} when every bit is set
     */
    public boolean has(int flag) {
        return AccessFlags.has(accessFlags, flag);
    }

    /**
     * A builder of a class outside the space — for the deterministic provider of the tests
     * and for the provider of the platform.
     *
     * @param name the binary name
     * @return the builder
     */
    public static Builder builder(String name) {
        return new Builder(name);
    }

    /** Builds an {@link ExternalClass} member by member. */
    public static final class Builder {

        private final String name;
        private int accessFlags;
        private boolean interfaceType;
        private boolean array;
        private String superclass;
        private final java.util.List<String> interfaces = new java.util.ArrayList<String>();
        private final java.util.List<ExternalMember> members = new java.util.ArrayList<ExternalMember>();

        private Builder(String name) {
            this.name = name;
        }

        /**
         * @param flags the {@code access_flags}
         * @return this builder
         */
        public Builder flags(int flags) {
            this.accessFlags = flags;
            return this;
        }

        /**
         * Marks the type as an interface.
         *
         * @return this builder
         */
        public Builder interfaceType() {
            this.interfaceType = true;
            return this;
        }

        /**
         * Marks the type as an array type.
         *
         * @return this builder
         */
        public Builder array() {
            this.array = true;
            return this;
        }

        /**
         * @param superclass the binary name of the superclass
         * @return this builder
         */
        public Builder superclass(String superclass) {
            this.superclass = superclass;
            return this;
        }

        /**
         * @param names the binary names of the direct interfaces
         * @return this builder
         */
        public Builder interfaces(String... names) {
            for (String n : names) {
                interfaces.add(n);
            }
            return this;
        }

        /**
         * Declares a field.
         *
         * @param memberName       the name
         * @param memberDescriptor the descriptor
         * @param memberFlags      the {@code access_flags}
         * @return this builder
         */
        public Builder field(String memberName, String memberDescriptor, int memberFlags) {
            members.add(new ExternalMember(memberName, memberDescriptor, memberFlags, false));
            return this;
        }

        /**
         * Declares a method — {@code <init>} for a constructor.
         *
         * @param memberName       the name
         * @param memberDescriptor the descriptor
         * @param memberFlags      the {@code access_flags}
         * @return this builder
         */
        public Builder method(String memberName, String memberDescriptor, int memberFlags) {
            members.add(new ExternalMember(memberName, memberDescriptor, memberFlags, false));
            return this;
        }

        /**
         * Declares a signature-polymorphic method.
         *
         * @param memberName       the name
         * @param memberDescriptor the descriptor
         * @param memberFlags      the {@code access_flags}
         * @return this builder
         */
        public Builder polymorphic(String memberName, String memberDescriptor, int memberFlags) {
            members.add(new ExternalMember(memberName, memberDescriptor, memberFlags, true));
            return this;
        }

        /**
         * @return the class
         */
        public ExternalClass build() {
            return new ExternalClass(name, accessFlags, interfaceType, array, superclass, List.copyOf(interfaces),
                    List.copyOf(members));
        }
    }
}
