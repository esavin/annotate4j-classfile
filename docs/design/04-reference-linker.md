# Reference Linker Design

## Overview

The renaming mechanism of the plan (`classfile-rename-plan.md`, a sibling of the
repository) renames a class, a method or a field in every file of a set at once — where the
member is declared and in every class that refers to it. The reference linker is the layer
that knows where every name is written and what every reference means: it is built over the
class space of [Class Space and Jar Writer](./03-class-space-and-jar-writer.md), it changes
no model, and the renaming mechanism — the pool editor
([Pool Editor](./05-pool-editor.md)), the edit plan and the `Renamer` of the plan's stages
4 to 6 — asks it what to change and what a change must preserve.

The linker is built in the package `annotate4j.classfile.link` in the order of the plan's
stage 3:

- **The classification of the index fields** (plan task 3.1): every field of the model that
  can hold an index into the constant pool has one `SiteKind`, the table of the kinds is
  checked against the type graph of the model, and the walk over a loaded model turns every
  index into a `ReferenceSite` with its address.
- **The reference sites and the roles of the entries** (plan task 3.2): where a file stores
  an index, in which roles a `Utf8` entry is read, who consumes a `NameAndType` entry, what
  uses a `String` entry, and what an opaque attribute hides.
- **The external declarations** (plan task 3.3): the classes the set does not hold, read
  from the platform of the running virtual machine through one interface, constructors and
  signature-polymorphic methods included.
- **Resolution, selection and the runtime views** (plan task 3.4): the files a virtual
  machine may run a multi-release jar with, what every class file declares, what every
  member reference means by section 5.4.3 of the JVM specification in every view, and when
  the versions of a class disagree.
- **The usage index and the post-link snapshot** (plan task 3.5): every place a class or a
  member is named or used, in one deterministic order, and the state of every reference
  in plain data the edit plan compares before and after a change.

This document grows with the tasks; the texts it relies on — the grammars of a descriptor
and of a signature — are [Renaming](./06-renaming.md).

## Architecture / Components

### SiteKind — what a `u2` field of the model is
**File:** src/main/java/annotate4j/classfile/link/SiteKind.java
**Purpose:** the classification of every ordered field of the model whose type can hold an
index into the constant pool. An index is a `u2`, so only a field of the type `short`,
`short[]` or `List<Short>` can be one; a field of the type `byte`, `int` or `long` is never
an index and has no kind at all.
**Features:**
- `NOT_POOL` — a counter, a length, a flag word, a version, an offset or the slot of a
  local variable: a `u2` that does not address the constant pool.
- The kinds of an index, which say what the entry at the index must be: `CLASS_INDEX` a
  `CONSTANT_Class_info`, `NAT_INDEX` a `CONSTANT_NameAndType_info`, `MEMBER_REF_INDEX` one
  of the three member references, `METHOD_HANDLE_INDEX`, `CONSTANT_INDEX` (a loadable
  constant, a dynamic constant, or the bootstrap argument whose tag selects the kind),
  `MODULE_INDEX`, `PACKAGE_INDEX`.
- The roles of a `CONSTANT_Utf8_info` entry, which say what its text is: `CLASS_NAME`,
  `DESCRIPTOR`, `SIGNATURE` — the three **type roles**, the texts that name classes by a
  grammar — and `MEMBER_NAME`, `ANNOTATION_ELEMENT`, `ENUM_CONSTANT`, `INNER_NAME`,
  `STRING`, `ANNOTATION_STRING`, `TEXT`.
- `isPoolIndex()`, `isTypeRole()` and `isUtf8Role()` answer the three questions the rest of
  the mechanism asks of a kind.

**API / Interface:**
```java
public boolean isPoolIndex()
public boolean isTypeRole()
public boolean isUtf8Role()
```

### SiteTable — the table and its self-check
**File:** src/main/java/annotate4j/classfile/link/SiteTable.java
**Purpose:** one row `<declaring class>#<field>` → `SiteKind` for every ordered field of
the type `short`, `short[]` or `List<Short>` that is reachable from `ClassFile` — 143 fields
in 71 classes — and the eight fields the specification allows to be zero.
**Features:**
- The rows are keyed by the class that *declares* the field, so a row of a base class —
  `Attribute#attributeNameIndex`, `CommonRefInfo#classIndex` — covers every subclass.
- Two lists whose name does not say `Index` are rows like the others: the `classes` of
  `NestMembers` and of `PermittedSubclasses`, and so are the lists of the `Module`
  attribute and the bootstrap arguments.
- One field has two kinds: `ConstValueIndex#constValueIndex` is `ANNOTATION_STRING` when
  the tag of the element value is `'s'`, and `CONSTANT_INDEX` for every other tag; the
  table has the second, and the linker tells them apart when it walks the instance.
- The fields the specification allows to be zero: `super_class` of `java.lang.Object`,
  `outer_class_info_index` and `inner_name_index` of an `InnerClasses` entry,
  `method_index` of `EnclosingMethod`, `module_version_index`, `requires_version_index`,
  `catch_type` of a catch-all handler and the `name_index` of an unnamed parameter. A zero
  there is no reference; a zero anywhere else is an index that leads nowhere.
- **The self-check.** The scope of the table is computed from the model itself: the
  `TypeGraphWalker` of core walks the type graph from `ClassFile` — the fields with
  `@FieldOrder`, the types of the fields, the arguments of the containers and the
  subclasses of the polymorphic structures — and every ordered field of one of the three
  index types it meets must have a row. A field without one is an `IllegalStateException`
  that names the class and the field; the linker runs the check when it is created, so a
  structure the model gains later without a row can not go unnoticed.

**API / Interface:**
```java
public static SiteKind kind(String row)
public static SiteKind kind(Class<?> owner, String field)
public static boolean zeroAllowed(String row)
public static boolean zeroAllowed(Class<?> owner, String field)
public static Map<String, SiteKind> rows()
public static Set<String> scope()
public static void check()
```

### Linker — the entry point
**File:** src/main/java/annotate4j/classfile/link/Linker.java
**Purpose:** built once over a class space (`ClassSpace.linker()`), it changes no model
and answers what the renaming asks: for every class file of the space, its
`FileSites`. The linker is created only when `SiteTable.check()` passes; it carries the
`versionStamp()` of the space it was built for, and `ClassSpace.linker()` gives the
linker of the current stamp. One linker serves concurrent requests — the test classes of
the suite run in parallel and share one linker per space, and a tool may ask one linker
from several threads — so every cache it fills on demand is a `ConcurrentMap`.
**Features:**
- `files()` — every class file of the space, base files and versioned files alike, in
  the order of the entries of the space.
- `file(ClassFileEntry)` — the sites and the roles of one class file; walked the first
  time it is asked for, and kept from then on.

**API / Interface:**
```java
public Linker(ClassSpace space)
public ClassSpace space()
public long versionStamp()
public List<ClassFileEntry> files()
public FileSites file(ClassFileEntry entry)
```

### InstanceWalker — the walk over a loaded model
**File:** src/main/java/annotate4j/classfile/link/InstanceWalker.java
**Purpose:** one pass over a loaded `ClassFile` that meets every structure — the constant
pool, the fields and the methods with their attributes, the instructions' `Code`
attributes with their exception tables and their own attributes, the annotations down to
the value of an element, the stack map frames — and reports every index field it meets.
**Features:**
- The walk is driven by the types of the model and by the site table, never by a name:
  for a structure it takes the ordered fields (`@FieldOrder`) of its class and of every
  superclass, superclass first, by their index; a field that can hold an index is a
  site; a field that holds a structure is descended into; a list of structures is walked
  element by element; a tag, an array of bytes, a counter of four bytes and a decoded
  text are skipped.
- The steps of a class are computed once per class of the model and shared by every
  instance.
- The context of a site is the path of the structures that hold it (`SiteAddress`), so a
  visitor knows the annotation an element belongs to, the method of a code array, the
  attribute a row belongs to.
- The kind of one field depends on the instance: `ConstValueIndex#constValueIndex` is
  `ANNOTATION_STRING` when the tag of the element value is `'s'`.
- The walk refuses what it does not know: a field that can hold an index without a row
  in the table, a list whose element type can not be resolved, or a structure that holds
  another one under a field the walk has no label for is an `IllegalStateException` that
  names the class and the field — a structure the model gains can not be skipped
  silently.

**API / Interface** (package-private):
```java
static void walk(ClassFile file, ValidationContext context, Visitor visitor)
```

### ReferenceSite and SiteAddress — where an index is stored
**File:** src/main/java/annotate4j/classfile/link/ReferenceSite.java,
src/main/java/annotate4j/classfile/link/SiteAddress.java
**Purpose:** one place of a class file where a number that can address the constant pool
is stored: the structure that holds the field, the field of the model, the value, and the
address.
**Features:**
- A site is a scalar field (`element` is `NO_ELEMENT`) or one element of an array or a
  list of indexes (its position). The operand of an instruction is a site whose owner is
  the instruction and whose `instructionOffset` is the offset of its opcode in `code[]`.
- The index is unsigned: a `u1` or a `u2` kept in a signed `byte` or `short`.
- The address of a site is its binary name with its multi-release identity, its source,
  and the address of the structure in the format of the validator:
  `org/yaml/snakeyaml/nodes/Node@base (<source>!<path>) / method #3 «tag» ()V / attribute «Code» / code[4]`.
  The element of a list adds its position: `... / attribute «Module» / uses_index[0]`.
- `SiteAddress` is the path from the class file to the structure; `enclosing(Class)`
  gives the nearest structure of a class on it — the `Code` attribute of an instruction,
  the method of a local variable table.
- `ReferenceSite.where(entry)` is the class file a location starts with — the binary name
  with its multi-release identity and the place it comes from — on its own: the renaming
  uses it as the address of a class in the problems of its requests.

**API / Interface:**
```java
public record ReferenceSite(ClassFileEntry entry, SiteKind kind, Object owner, String field, int element, int index,
                            int instructionOffset, SiteAddress address)
public boolean isInstruction()
public String location()
public <T> T enclosing(Class<T> type)
public static String where(ClassFileEntry entry)
```
```java
public SiteAddress parent()
public Object structure()
public String label()
public String suffix()
public <T> T enclosing(Class<T> type)
```

### FileSites — what the walk found in one class file
**File:** src/main/java/annotate4j/classfile/link/FileSites.java
**Purpose:** the sites of one class file in a fixed order, and the roles of every
`CONSTANT_Utf8_info` entry of its pool.
**Features:**
- `sites()` holds the operands of the instructions of a `Code` attribute the model could
  decode: `ldc`, `ldc_w` and `ldc2_w` are `CONSTANT_INDEX`, the member accesses and the
  `invoke` instructions `MEMBER_REF_INDEX`, `invokedynamic` `CONSTANT_INDEX`, `new`,
  `anewarray`, `checkcast`, `instanceof` and `multianewarray` `CLASS_INDEX`. A `code[]`
  the model could not decode contributes no operand: the raw bytes stay what they are.
- **The roles of a `Utf8` entry** (`roles()`, `roles(utf8Index)`, `roleSites(utf8Index)`)
  are the kinds of every field that points at it. The name of the class is a
  `CLASS_NAME`; a descriptor a `DESCRIPTOR`; the name of a field that a string constant
  spells is a `MEMBER_NAME` and a `STRING` on one entry; the class literal of an annotation
  is a return descriptor — `Lpkg/Point;`, or `V` for `void.class` — read through
  `ClassInfoIndex`; the string of an element of an annotation is an `ANNOTATION_STRING`,
  not a string constant. An index that is 0, past the end of the pool or not a `Utf8` entry
  has no roles: a zero the specification allows is seen as a site and is no reference.
- **Type roles only** (`typeOnly(utf8Index)`): the entry has roles and all of them are
  `CLASS_NAME`, `DESCRIPTOR` or `SIGNATURE`. Only such a text is rewritten by the grammars
  of the [Renaming](./06-renaming.md) texts; an entry with any other role — a string
  constant, a member name — is copied and the type sites are pointed at the copy.
- **In place or a copy** (`editableInPlace(utf8Index)`): the entry is type-only and the
  file has no opaque attribute. A custom attribute may read the same entry through an
  index of its own that no table sees, so in a file that has one the type entries are
  copied rather than edited in place.
- **The consumers of a `NameAndType` entry** (`nameAndTypeConsumers(index)`): every
  `NAT_INDEX` site that points at it — the member references, the dynamic constants and
  the call sites, the `method_index` of an `EnclosingMethod` attribute. A member reference
  and a call site can share one entry; the entry is exclusive only when one kind of
  consumer wants the same name and descriptor.
- **The uses of a `String` entry** (`stringUses(index)`): the operand of an `ldc`, the
  `constantvalue_index` of a constant field and the arguments of a bootstrap method that
  point at it.
- **What the linker can not see** (`hasOpaqueAttributes()`, `problems()`): one
  `W-OPAQUE-ATTRIBUTE` for every attribute the specification does not define, at the
  address of the attribute. The bytes of such an attribute are kept as they are and give
  no role: whatever names they hold are outside what the renaming can rewrite.

**API / Interface:**
```java
public ClassFileEntry entry()
public List<ReferenceSite> sites()
public Map<Integer, Set<SiteKind>> roles()
public Set<SiteKind> roles(int utf8Index)
public List<ReferenceSite> roleSites(int utf8Index)
public boolean typeOnly(int utf8Index)
public boolean editableInPlace(int utf8Index)
public List<ReferenceSite> nameAndTypeConsumers(int nameAndTypeIndex)
public List<ReferenceSite> stringUses(int stringIndex)
public boolean hasOpaqueAttributes()
public List<RenameProblem> problems()
```

### RenameProblem — a problem of the renaming
**File:** src/main/java/annotate4j/classfile/rename/RenameProblem.java
**Purpose:** one problem the renaming mechanism reports — what, how serious and where — in
the form of a `Violation` of the validator, with the code of the plan in the place of the
id of a rule. The reference linker is its first producer (`FileSites.problems()`); the
`Renamer` of the plan's stage 5 builds its report of the same records.
**Features:**
- `Severity.ERROR` blocks the application of a set of requests; `Severity.WARNING` does
  not.
- `OPAQUE_ATTRIBUTE` is the code `W-OPAQUE-ATTRIBUTE`.

**API / Interface:**
```java
public record RenameProblem(String code, Severity severity, String message, String location)
public boolean isError()
```

### ExternalDeclarationProvider — where the other classes come from
**File:** src/main/java/annotate4j/classfile/link/ExternalDeclarationProvider.java
**Purpose:** the classes and interfaces the class space does not hold — the superclasses
and superinterfaces of the classes of the space and the declarations a reference can
resolve to — read through one interface, so that the resolver asks one question whatever
the answer comes from.
**Features:**
- `platform()` is the default: the platform classes of the running virtual machine.
- `none()` knows nothing: every class outside the space is unknown.
- `externalClass(binaryName)` gives the class or empty. Empty means <b>unknown</b>: the
  class is not there, or it can not be read — the renaming treats an unknown external
  class as a class it can not vouch for (decision D2 of the plan), never as a failure of
  the linker.
- The tests give the linker a deterministic provider with the same interface
  (`src/test/java/annotate4j/classfile/link/FixedExternals.java`).

**API / Interface:**
```java
Optional<ExternalClass> externalClass(String binaryName)
```

### PlatformExternalDeclarationProvider — the platform of the running virtual machine
**File:** src/main/java/annotate4j/classfile/link/PlatformExternalDeclarationProvider.java
**Purpose:** the provider by default (decision D20): every class of the platform modules,
read with reflection through `ClassLoader.getPlatformClassLoader()`.
**Features:**
- A class is loaded with `Class.forName(name, false, loader)`: it is never initialized.
- **The system class path is not consulted.** In the tests the jars of the corpus lie on
  it, and their classes must not answer for the platform; a provider with the system
  loader would make a resolution depend on what the test class path happens to hold.
- The flags, the superclass, the direct interfaces, the fields and the methods of the
  class are read, and the constructors too: they are members under the name `<init>`,
  because `getDeclaredMethods` does not give them and a reference to a constructor
  resolves like any other method.
- A signature-polymorphic method is marked by the definition of the JVM specification,
  section 2.9.3 — declared in `java.lang.invoke.MethodHandle` or
  `java.lang.invoke.VarHandle`, one formal parameter of `Object[]`, `ACC_NATIVE` and
  `ACC_VARARGS` — not by a list of names: `invoke`, `invokeExact` and the access methods
  of `VarHandle` are found whatever descriptor a reference spells.
- An array type is known whatever its component type is: the direct superclass of every
  array type is `java/lang/Object`, it implements `java.lang.Cloneable` and
  `java.io.Serializable`, and it declares no member.
- A failure of reflection is never an exception of the linker: a class the loader does
  not load, and a class whose declared members can not be read — a method whose
  signature names a type that is not there makes `getDeclaredMethods` fail with a
  `NoClassDefFoundError` — are unknown (`LinkageError` and runtime exceptions are caught
  at the two places where reflection reads).
- Every answer is kept: a class is read once per provider.

**API / Interface:**
```java
public PlatformExternalDeclarationProvider()
public PlatformExternalDeclarationProvider(ClassLoader loader)
public Optional<ExternalClass> externalClass(String binaryName)
```

### ExternalClass and ExternalMember — a class outside the space
**File:** src/main/java/annotate4j/classfile/link/ExternalClass.java,
src/main/java/annotate4j/classfile/link/ExternalMember.java
**Purpose:** what the resolver needs to know of a class or an interface it can not read
from the class file: its flags, whether it is an interface or an array, its superclass and
its interfaces by binary name, and every member it declares with its descriptor and its
flags.
**Features:**
- `member(name, descriptor)` is the member declared with exactly that name and
  descriptor; `declares(...)` whether there is one.
- `polymorphic(name)` is the signature-polymorphic method declared under that name,
  whatever descriptor a reference spells.
- `ExternalClass.builder(name)` builds one member by member — for the provider of the
  platform and for the deterministic provider of the tests.
- An interface has no superclass here (`null`); the rule of the specification that makes
  the public non-static methods of `Object` the fallback of an interface method lookup is
  applied by the resolver, not hidden in the data.

**API / Interface:**
```java
public record ExternalClass(String name, int accessFlags, boolean interfaceType, boolean array, String superclass,
                            List<String> interfaces, List<ExternalMember> members)
public Optional<ExternalMember> member(String memberName, String memberDescriptor)
public Optional<ExternalMember> polymorphic(String methodName)
public boolean declares(String memberName, String memberDescriptor)
```
```java
public record ExternalMember(String name, String descriptor, int accessFlags, boolean signaturePolymorphic)
```

### AccessFlags — the flags and what they say
**File:** src/main/java/annotate4j/classfile/link/AccessFlags.java
**Purpose:** the `ACC_*` flags of the specification as the class file keeps them, with
`has(flags, flag)`, `level(flags)` — the access level of a member — and `describe(flags)`
for the messages of the reports.

**API / Interface:**
```java
public static boolean has(int flags, int flag)
public static int level(int flags)
public static String describe(int flags)
```

### RuntimeView — the files a virtual machine may run
**File:** src/main/java/annotate4j/classfile/link/RuntimeView.java
**Purpose:** one set of class files of the space (plan task 3.4): the base view, or the view
of a runtime {@code N}. In the view of the runtime {@code N} every class is its newest file
not above {@code N}, the base file counting as the version 0.
**Features:**
- `Linker.views()` gives the base view and one view per multi-release threshold of the
  space — every version {@code N} a versioned file of the space has — by ascending
  runtime. A space without versioned files has the base view only.
- `effective(name)` is the file the view selects for a class, or {@code null} for a class
  the view has no file for (a class that exists only as versioned files, below its lowest
  version) or that the space does not hold.
- A file is checked in every view that selects it: a base file only in the base view when
  the class has versioned files, a versioned file from its version up. This is the
  <b>global</b> view of the plan: the versions of the caller and of the callee are chosen
  independently, so a caller that has a base file only runs with {@code B/17} from the
  runtime 17 on, and {@code A/9} runs with {@code B/17} too.
- The views model the physical layout. Whether a virtual machine reads the versioned files
  at all is decided by the manifest ({@code Multi-Release: true}), which the jar writer
  reports.

**API / Interface:**
```java
public int runtimeVersion()
public boolean isBase()
public String name()
public ClassFileEntry effective(String nodeName)
public boolean selects(ClassFileEntry entry)
public List<ClassFileEntry> selected()
```

### EntryInfo and Supertypes — what a file declares
**File:** src/main/java/annotate4j/classfile/link/EntryInfo.java,
src/main/java/annotate4j/classfile/link/Supertypes.java
**Purpose:** the class of a file, its flags, its superclass and its interfaces, every field
and every method it declares with the flags and the position in its table, its nest and the
classes it permits. Read from the file once, per file: two versions of a multi-release
class can declare different supertypes.
**Features:**
- A member is keyed by {@code name:descriptor}; the constructor and the initializer are
  methods under their own names.
- Nothing throws on a malformed file: an index that leads nowhere gives no name, and the
  member or the supertype is left out.
- `Supertypes` is the public view: `module` for a descriptor, `superclass` {@code null}
  for {@code java.lang.Object}, an interface and a module descriptor.

**API / Interface** (`Supertypes`):
```java
public record Supertypes(String name, int accessFlags, boolean module, boolean interfaceType, String superclass,
                         List<String> interfaces, String nestHost, List<String> nestMembers,
                         List<String> permittedSubclasses)
```

### MemberKey and Declaration — a member and the file that declares it
**File:** src/main/java/annotate4j/classfile/link/MemberKey.java,
src/main/java/annotate4j/classfile/link/Declaration.java
**Purpose:** the identity of a member. The logical key is {@code owner#name:descriptor};
the physical key of a declaration adds the multi-release file: {@code owner@base#m:()V},
{@code owner@17#m:()V}. A member of a class outside the space has the logical form.
**Features:**
- `MemberKey.of(owner, name, descriptor)` is logical; `in(version)` makes it physical;
  `logical()` drops the file.
- A field is a member whose descriptor does not start with {@code (}.
- A `Declaration` is a physical key with its file, its flags and its position in the
  table of the file, from 1.

**API / Interface:**
```java
public record MemberKey(String owner, String name, String descriptor, int entryVersion)
public static MemberKey of(String owner, String name, String descriptor)
public MemberKey in(int version)
public MemberKey logical()
public boolean isPhysical()
public boolean isField()
```
```java
public record Declaration(MemberKey key, ClassFileEntry entry, int accessFlags, int position)
```

### Resolution — what a reference means in a view
**File:** src/main/java/annotate4j/classfile/link/Resolution.java,
src/main/java/annotate4j/classfile/link/RefKind.java
**Purpose:** the result of the lookup of the JVM specification, section 5.4.3, for one
symbolic reference to a member in the hierarchy of one view, and where the declaration was
found.
**Features:**
- `Linker.resolutions(entry)` resolves every member reference of a file in every view that
  selects the file; `Linker.resolve(view, entry, poolIndex)` answers for one.
- `RefKind` is the kind of the reference — field, method, interface method — by the tag of
  the entry; it selects the rule.
- `Origin` is where the member the reference names is declared: {@code DECLARED_IN_OWNER},
  {@code DECLARED_IN_ANCESTOR} (the owner is in the space and so is an ancestor that
  declares the member), {@code EXTERNAL_OWNER} (the class the reference names is not in the
  space), {@code EXTERNAL_ANCESTOR} (the owner is in the space, nothing in it declares the
  member). They are the four outcomes of the audit of the plan, section 3.1, and they are a
  property of the reference and of the space, not of the order in which the rules find a
  declaration — that order is in {@code targets()}.
- `Status` is the outcome of the lookup: {@code RESOLVED} for one declaration,
  {@code CANDIDATES} when the specification lets a virtual machine choose arbitrarily among
  several — the linker keeps the set, it never picks one — and {@code UNRESOLVED} with the
  reason.

**API / Interface:**
```java
public record Resolution(RuntimeView view, ClassFileEntry entry, int poolIndex, RefKind kind, String owner, String name,
                         String descriptor, Origin origin, Status status, List<MemberKey> targets, String reason)
```

### LogicalMember — a member of the space without its file
**File:** src/main/java/annotate4j/classfile/link/LogicalMember.java
**Purpose:** what the renaming may address without saying which multi-release file: a member
by owner, name and descriptor, with the answer whether the files of its class agree
(decision D15 of the plan).
**Features:**
- `FOUND`: declared, and the declarations agree — or there is one. A member that exists in
  one version only is found, in that file.
- `NOT_FOUND`: no file of the class declares it, or the space does not hold the class (a
  module descriptor is never a class with members).
- `DIVERGES`: the files declare it with different access flags; or it is not private and the
  superclass or the interfaces of the class differ between the files, since they decide
  what the member overrides and what resolves to it. One `E-MR-DIVERGES` per file, at the
  address of the file.
- `Linker.declaration(entry, name, descriptor)` gives the declaration in one file.

**API / Interface:**
```java
public LogicalMember member(String owner, String name, String descriptor)
public Optional<Declaration> declaration(ClassFileEntry entry, String name, String descriptor)
```

### Resolver — the lookup of section 5.4.3 in a view
**File:** src/main/java/annotate4j/classfile/link/Resolver.java
**Purpose:** the lookup of a member reference by the rules of the JVM specification,
section 5.4.3, in the hierarchy of one view: the files the view selects for the classes of
the space and the classes the provider knows are walked as one hierarchy. A lookup of the
same reference in a view is made once. The resolver keeps two caches of its own, the
lookups of the references (`lookups`) and the types of the hierarchy (`types`); both are
`ConcurrentHashMap`s, for the linker asks the same view's resolver from parallel requests
(plan `core-loader-performance-plan.md`, task C.0).
**Features:**
- **Field** (5.4.3.2): the class itself, then its direct superinterfaces, recursively, then
  its superclass, recursively.
- **Method** (5.4.3.3): an interface as the owner is refused ({@code UNRESOLVED}: a virtual
  machine throws an {@code IncompatibleClassChangeError}); then the class and its
  superclasses — a class that declares exactly one method of the name and it is signature
  polymorphic resolves to it whatever the descriptor of the reference; then the
  superinterfaces: the one maximally-specific non-abstract method.
- **Interface method** (5.4.3.4): a class as the owner is refused; the interface itself;
  a public non-static method of {@code Object} — {@code toString}, not the protected
  {@code clone}, never a private one; then the superinterfaces as above. A private or
  static method of a superinterface is never inherited.
- **Candidate sets.** When several abstract methods of unrelated superinterfaces, or two
  unrelated defaults, are equally specific, the specification lets a virtual machine choose
  arbitrarily. The linker keeps every candidate ({@code Status.CANDIDATES}) and never picks
  one: a renaming must refuse them, and it needs the whole set to know why. Over the base
  files of the corpus there are 2 in snakeyaml, 7 in jackson-core and 86 in guava.
- **Unknown ends a chain.** A class neither the space nor the provider knows stops the
  lookup where it is met: the result is {@code UNRESOLVED} with a reason that names the
  class — the owner, a superclass of the chain, a superinterface — because the member may
  be declared there. Over the corpus this happens only in kotlin-stdlib 1.0.7, whose
  runtime classes are not in the jar: 465 references, every one to a class outside the
  space. An array type is a class whatever its
  component type is: its superclass is {@code Object} and it declares no member, so a
  reference to {@code [I.clone()} resolves to {@code Object.clone}.
- **Subtypes and overrides.** `isSubtype` walks the superclass and the interfaces of a
  class; `canOverride` is section 5.4.5 — not private, and public, or protected, or of the
  default access in the same run-time package, or meeting transitively through a public or
  protected method of a class between the two. The rule itself is `OverrideRules.canOverride`
  (src/main/java/annotate4j/classfile/link/OverrideRules.java), asked of an
  `OverrideContext` (src/main/java/annotate4j/classfile/link/OverrideContext.java): the
  resolver is one, and the renaming mechanism asks the same rule of the world before and
  the world after a renaming ([Renaming](./06-renaming.md)), so that what the resolver
  selects and what the renaming preserves are one relation.
- **The four outcomes.** The origin of a reference is computed from what the space
  declares, not from what the lookup found: a method that a superclass outside the space
  declares is found before one that an interface inside the space declares (5.4.3.3
  searches the class chain first), and the reference still names a member the space
  declares. With this definition the numbers of the audit of the plan are reproduced
  exactly (see the corpus test).

### Invocation and Selection — a virtual invocation
**File:** src/main/java/annotate4j/classfile/link/Invocation.java,
src/main/java/annotate4j/classfile/link/Selection.java
**Purpose:** `Linker.invocations(entry)` gives every instruction of a file that invokes a
  method with the member reference it addresses; `Linker.selection(view, site)` says what
  a {@code invokevirtual} or an {@code invokeinterface} selects in a view for every class
  of the space the invocation may run on (section 5.4.6).
**Features:**
- The run-time classes are the classes of the view that are subtypes of the class the
  reference names — classes only: the run-time class of an object is never an interface.
- A private resolved method is the selected method. Otherwise the class chain of the
  run-time class holds the first declaration that can override the resolved method — the
  class chain before a default, which is what makes {@code C extends Base implements I}
  select {@code Base.m} for an {@code invokeinterface I.m}; failing that exactly one
  maximally-specific non-abstract superinterface method is selected.
- One method: the selection. None: the method is not implemented ({@code AbstractMethodError}
  at run time). Several: two unrelated defaults ({@code IncompatibleClassChangeError} at
  run time). The selection for a candidate set is the union over the candidates.
- `externalPossible` says whether a class outside the space may be the run-time class:
  the owner is an interface, or a class that is not final.

**API / Interface:**
```java
public record Invocation(ReferenceSite site, String mnemonic, String owner, String name, String descriptor)
public boolean isVirtual()
```
```java
public record Selection(RuntimeView view, ReferenceSite site, Resolution resolution, Map<String, List<MemberKey>> selected,
                        boolean externalPossible)
public List<MemberKey> selected(String runtimeClass)
public boolean isIndefinite()
```

### Usage — one use of a member
**File:** src/main/java/annotate4j/classfile/link/Usage.java,
src/main/java/annotate4j/classfile/link/UsageKind.java
**Purpose:** what `Linker.uses(MemberKey)` returns: how a place uses a member, where, and —
for a use the rules of the specification decide — in which view, and for a selection on
which run-time class.
**Features — the kinds of a use:**
- `RESOLUTION`: a member reference of the constant pool resolves to the member in a view.
  The place is the {@code name_and_type_index} site of the reference entry — the address
  of the entry of the pool, also for a file whose {@code code[]} can not be decoded.
- `CANDIDATE`: the reference resolves to a set the specification lets a machine choose
  from, and the member is one of the candidates.
- `SELECTION`: a {@code invokevirtual} or {@code invokeinterface} selects the member for a
  run-time class of the space; the place is the operand of the instruction, the class is
  named. This is what tells a use of a method declared in an ancestor apart from the
  reference: the reference may be named through a descendant, and the invocation is what
  the renaming has to keep consistent.
- `INVOCATION`: an {@code invokespecial} or an {@code invokestatic} resolves to the member.
- `METHOD_HANDLE`: a {@code CONSTANT_MethodHandle_info} — a bootstrap method, or an argument
  of one — refers to the member.
- `ENCLOSING_METHOD`, `ANNOTATION_ELEMENT`, `ENUM_CONSTANT`: facts of a file that name a
  member without a reference to it — the method an {@code EnclosingMethod} attribute says a
  class is declared in, the method of an annotation type that declares an element, the
  field of an enumeration a constant of an annotation element names. They belong to no
  view, and they are indexed under the physical key of every file of the class, because
  the annotation element or the constant is the same in every version.
- `UNKNOWN`: the file has a {@code code[]} the model could not decode; its references are
  resolved — the pool is read all the same — and whether its instructions use the member
  can not be told (decision D19 of the plan). The file reports
  {@code E-UNPARSABLE-CODE} at the address of the method (`Linker.problems(entry)`), and
  the renaming refuses a request that changes the file or relies on what its code does.
- A dynamic call site is not a use of a method: a {@code CONSTANT_InvokeDynamic_info} that
  shares its {@code NameAndType} entry with a method reference is a consumer of that entry
  (`FileSites.nameAndTypeConsumers`) and nothing more — its name is the name of a call
  site, not of a member (decision D5 of the plan).

**API / Interface:**
```java
public record Usage(UsageKind kind, MemberKey member, ReferenceSite site, RuntimeView view, String runtimeClass)
public String location()
```
```java
public List<Usage> uses(MemberKey member)
```

### mentions — where a class is named
**File:** src/main/java/annotate4j/classfile/link/UsageIndex.java (through `Linker.mentions`)
**Purpose:** every site that names a class: a {@code CONSTANT_Class_info} entry — through
any field or instruction that holds its index, an array of the class included — a
descriptor that contains it, and a signature that names it by its full binary name or as
the outer class of a suffix form. A string constant that spells the name is not a place
where the class is named; that is a warning of the renaming ({@code W-STRING-OLD-NAME}),
and the plan keeps the two apart.

**API / Interface:**
```java
public List<ReferenceSite> mentions(String className)
```

### Families — the members one name renames

The renaming of a member is the renaming of a family (plan task 6.1): the members the
relations of the JVM specification tie to it, and that take one name together. The closure
is computed over the linker of the space, from the snapshot of it:

- **The override closure** (section 5.4.5): the declarations of the same name and
  descriptor in the ancestors and in the descendants of the class of the member, which the
  rule of `OverrideRules` ties to it — either direction. A static and a private method
  have no relations and are alone in their family; a field is never overridden.
- **The selection closure** (section 5.4.6): the method a virtual invocation resolves to
  and the methods it selects for the run-time classes of the space are one family —
  renaming the one without the other would change what the invocation runs.
- **The candidate sets** (sections 5.4.3.3 and 5.4.3.4): the members of one set of
  candidates — the declarations a virtual machine chooses from arbitrarily — are one
  family: the renaming keeps the set whole or refuses it with `E-AMBIGUOUS-RESOLUTION`.

The closure is computed for the request of a member by `Families.family`, and for the
whole space by `Renamer.families()` — every non-private instance method that a file
declares and that no listed family holds already, in the order of the classes of the
space. A member of a family that is not of the space joins it through a selection or
a candidate set, and the request is refused with `E-EXTERNAL-OVERRIDE` or
`E-AMBIGUOUS-RESOLUTION`: the mechanism never renames a phantom.

### LinkSnapshot — the state of every reference, to compare
**File:** src/main/java/annotate4j/classfile/link/LinkSnapshot.java,
src/main/java/annotate4j/classfile/link/SiteRef.java,
src/main/java/annotate4j/classfile/link/ResolutionState.java,
src/main/java/annotate4j/classfile/link/SelectionState.java,
src/main/java/annotate4j/classfile/link/UsageState.java
**Purpose:** the state of every reference, every invocation and every use at one version
stamp, as plain data: no live object of the linker, so the state a linker finds after a
  renaming can be compared with the state before it.
**Features:**
- A place is named by a {@code SiteRef}: the position of its file in the space, the class
  with the identity of its version, and the number of the site in the file. These are
  coordinates a renaming does not move — the number of a site follows the structure of
  the file, not the texts of its pool. The sites of the entries of the pool are the first
  sites of a file and keep their numbers; a site after them is numbered down from
  `Integer.MAX_VALUE` by its distance from the first site after the pool, so that entries
  a renaming adds to the end of the pool move no site (the numbers keep the order of the
  walk). The address is asked from the linker: {@code Linker.address(SiteRef)}.
- `ResolutionState`: the reference, the view, the status and the targets — physical keys
  with the identity of the multi-release file. `SelectionState`: the resolved method and
  the method every run-time class selects. `UsageState`: kind, member, place, view,
  run-time class.
- **One order for everything:** the file in the space, the view, the site of the file, the
  kind of the use. It is the order of `Linker.files()`, of `Linker.resolutions(entry)` and
  of `Linker.uses(...)`, so a report and the snapshot read the same way, and two snapshots
  of one space are equal.
- `renamed(classNames, members)` is the state an edit plan expects after a renaming: the
  classes and the members mapped — a reference is mapped as a member too, and a
  declaration keeps the file that declares it — and the files and the places the same.

**API / Interface:**
```java
public record LinkSnapshot(long versionStamp, List<ResolutionState> resolutions, List<SelectionState> selections,
                           List<UsageState> usages)
public LinkSnapshot renamed(UnaryOperator<String> classNames, UnaryOperator<MemberKey> members)
```
```java
public record SiteRef(int file, String entry, int site)
```
```java
public LinkSnapshot snapshot()
public String address(SiteRef site)
public List<RenameProblem> problems(ClassFileEntry entry)
```

## Design Decisions

- **An explicit table, not a heuristic by the name.** The validator's rule S-06 finds the
  index fields of the model by the name `Index` plus a short list of exceptions, and that
  heuristic missed the two `classes` lists. The linker can not afford a miss — a name that
  is not rewritten stays in the file — so its table is written out field by field from the
  specification, and its completeness is proved against the type graph, not against names.
- **The self-check is a property of the model, not of the table.** `scope()` is what the
  model *is*; `rows()` is what the table says. Equality of the two is the check, so a field
  that leaves the model makes a row of the table orphaned — visible in `rows()` — and a
  field that enters it makes the check fail.
- **143 fields in 71 classes, not 144 in 72.** The audit of the plan counted the ordered
  index fields of the sources and found 144 in 72 classes. The scope of the self-check is
  the type graph from `ClassFile`, and one of the classes of the count —
  `ConstantPoolContainer`, with its `constantPoolCount` — is not in that graph: nothing of
  the model holds or uses it. The test of the table pins both numbers.
- **A field of the type `byte`, `int` or `long` has no row.** The plan's table of section
  4.3.1 lists such fields under `NOT_POOL` — `attribute_length`, the `tag` of a constant,
  the indexes of the `target_info` that are a `u1` — to say that they are not indexes. The
  self-check scope excludes them by type, so a row for them would be a row nothing reads;
  the linker skips them by their type.

- **The walk is generic, its proof is not.** The walk over a loaded model knows nothing
  of the model but its types, which is what makes it complete by construction — but a
  generic walk can skip a structure nobody told it about and still look complete. The
  completeness is therefore proved against an independent oracle:
  `src/test/java/annotate4j/classfile/tests/corpus/SiteOracle.java` lists the index
  fields of a class file structure by structure with the typed accessors of the model and
  a chain of `instanceof` over every class, and `LinkerCorpusTest` pairs the two lists
  over every class file of the corpus: every index the oracle finds must be a site of the
  linker with the same owner, the same kind and the same value, and the linker must find
  nothing else. Removing a row from the table is caught by the self-check; skipping a
  nested list is caught by the oracle.
- **A field the walk does not know is refused, not skipped.** The labels of the structures
  are the one place where the walk enumerates the model by class; a new structure there
  would make the walk fail with the class and the field, the same way a field without a
  row does. A silent skip would be a name the renaming never rewrites.
- **The addresses are those of the validator.** The linker builds them with
  `ValidationContext.of(ClassFile)`, so `method #3 «tag» ()V / attribute «Code»` means
  the same place in a violation of the validator and in a problem of the renaming; the
  structures the validator addresses as a whole (the rows of a local variable table, the
  element values of an annotation) get a row or a part appended, and an instruction is
  `code[offset]`.
- **An element of a list of indexes stands out by its position.** The validator reports
  a broken index of `interfaces` or of `bootstrap_arguments` at the address of the
  structure; the renaming redirects one element of such a list, so its site adds
  `uses_index[0]` — the field as the specification spells it and the position.
- **A nested annotation takes the address of its value.** `element_value_pairs[4] «nested»`
  holds an `AnnotationValue` that holds the annotation; the annotation is addressed as the
  value of the element (`... / value`), and its own elements as parts of it, rather than
  as `... / value / annotation`.
- **A role is what a field makes of an entry, not what its text looks like.** The audit of
  the plan found in every jar dozens of `Utf8` entries that are at once the name of a
  member and the value of a string constant (62 in snakeyaml, 136 in jackson-core, 72 in
  guava: the corpus test pins the three numbers). The text can not tell the two apart;
  the fields that point at it can, so the roles are collected from the sites of the walk
  and an entry is rewritten in place only when every site wants the same kind of change.
- **An opaque attribute is reported, never guessed.** A custom attribute holds bytes the
  model does not interpret; they may hold indexes into the pool. The linker reads nothing
  into them — a class name that an opaque attribute happens to name keeps the one role
  the table sees — and says so with a warning at the address of the attribute; the editor
  prefers copies in such a file.
- **The provider reads the platform, never the class path of the process.** The running
  virtual machine knows two kinds of classes: its platform and whatever lies on the
  module and class paths of the process. Only the platform is a stable answer — the
  class path holds, in the tests, the very jars the linker analyses, and in a build tool
  whatever the build puts there. A library the renamed set depends on is therefore
  unknown to the default provider (the plan defers reading library jars to its second
  version), and the renaming reports an unknown external superclass instead of guessing.
- **Unknown is an answer, not an error.** `Optional.empty()` from the provider means
  "this class can not be vouched for". The resolver carries the unknown on: a lookup that
  reaches an unknown class stops there and reports that it may have found the member, or
  may not; nothing throws.
- **The definition of the specification decides what is signature polymorphic.** A list
  of names would break with the next access method of `VarHandle`; the three conditions of
  section 2.9.3 are checked on the reflected method.
- **Constructors are members.** The plan's audit of the first draft found that
  `getDeclaredMethods()` alone left `new` and `invokespecial <init>` unresolved in the
  external classes.
- **A view per threshold, never per file.** A virtual machine that runs a multi-release jar
  picks one runtime and uses it for every class; the linker therefore builds the base view
  and one view per version that occurs in the space, and resolves every file in every view
  that selects it. The versions of the caller and of the callee are not synchronized: a
  caller with a base file only is the effective caller at every runtime.
- **The four outcomes of the audit are a property of the reference.** The first
  implementation derived the origin from what the rules found, and the base files of guava
  counted 420 / 102 where the audit counted 422 / 100. The two references were
  {@code SoftValueReference.get()} and {@code WeakValueReference.get()}: {@code get()} is
  declared by {@code java.lang.ref.SoftReference}, outside the space, and by the interface
  {@code ValueReference}, inside it. The rules of the specification find the superclass
  method first, which is right for what the invocation runs, and the reference still names
  a member the space declares, which is what the renaming has to know. The origin is now
  computed from the declarations of the space and the rules fill {@code targets()}; all
  three artifacts reproduce the numbers of the audit.
- **A candidate set is kept whole.** The specification allows a virtual machine to pick
  any of several equally specific abstract interface methods. The linker records the set
  and the selection computes what each candidate would select; a renaming that could keep
  only some of them consistent is refused in the plan's stage 6, never resolved by
  dropping a candidate.
- **The order of the snapshot is the order of the space, not the order of the names.** The
  first index sorted its states by the name of the file, and the corpus test found it:
  {@code CharMatcher$10} comes before {@code CharMatcher$1} as a string, and a thousand
  files of guava had their states in another order than the linker answered in. The place
  of a site now carries the position of its file in the space, and everything the index
  gives — mentions, uses, the snapshot — is in the order of the files of the space, then
  the views, then the sites.
- **A fact of a file belongs to the member in every version of its class.** An annotation
  element is named in files that have nothing to do with the annotation type, and the
  method of the annotation type may be declared in several multi-release files; the use is
  indexed under the physical key of each declaration, so that a renaming addressed to one
  file or to the logical member finds it either way. For an annotation element the
  descriptor of the method is derived from the type of the value — the same derivation the
  compiler makes when it declares the method of the annotation type.
- **A file with an unreadable {@code code[]} is opaque as a whole.** Its constant pool is
  read and its references are resolved, so the entries of the pool are still uses; but
  what its instructions do with them is not known, and every reference of the file is
  reported a second time as a use of an unknown kind. The methods of the file whose code
  could be decoded still give their invocations — a fact is a fact — and the file reports
  {@code E-UNPARSABLE-CODE} for each method that could not.
- **A divergence is refused, not resolved.** When two files of one class declare a member
  differently, or when the class changes its superclass between two versions, the renaming
  can not rename "the" member: the plan's rule is to refuse with `E-MR-DIVERGES` and the
  addresses of the versions rather than to pick a file. A private member is the exception
  the hierarchy does not concern: it inherits nothing and overrides nothing, so only its
  flags have to agree.
- **The files are walked on demand.** A linker over a space of a thousand classes is
  cheap to create; a class file is walked the first time its sites are asked for and the
  result is kept.
- **Every cache is concurrent.** One linker is shared by the parallel callers of a space
  (the test classes of the suite run with surefire `parallel=classes`), and its lazy maps
  — `walked`, `infos`, `resolvers`, `resolutions`, `members`, `invocations` — and the two
  maps of each `Resolver` (`lookups` and `types`) are filled by `computeIfAbsent` while the
  requests run. Plain `HashMap`s in the resolver let two threads corrupt a resize and fail
  with `ConcurrentModificationException`; `ConcurrentHashMap`s keep the answers identical
  to a sequential run (`ResolverConcurrencyTest`, plan `core-loader-performance-plan.md`,
  task C.0).

## Source Files

### Main
- src/main/java/annotate4j/classfile/link/SiteKind.java - the kinds of a `u2` field of the model
- src/main/java/annotate4j/classfile/link/SiteTable.java - the table of the kinds and its self-check against the type graph
- src/main/java/annotate4j/classfile/link/Linker.java - the linker of a class space
- src/main/java/annotate4j/classfile/link/InstanceWalker.java - the walk over a loaded model
- src/main/java/annotate4j/classfile/link/ReferenceSite.java - a place where an index is stored
- src/main/java/annotate4j/classfile/link/SiteAddress.java - the path to a structure and its address
- src/main/java/annotate4j/classfile/link/FileSites.java - the sites, the roles, the consumers, the uses and the opaque attributes of one class file
- src/main/java/annotate4j/classfile/rename/RenameProblem.java - a problem of the renaming: code, severity, message, location
- src/main/java/annotate4j/classfile/link/ExternalDeclarationProvider.java - where the classes outside the space are read
- src/main/java/annotate4j/classfile/link/PlatformExternalDeclarationProvider.java - the platform classes of the running virtual machine
- src/main/java/annotate4j/classfile/link/ExternalClass.java - a class or an interface outside the space, and its builder
- src/main/java/annotate4j/classfile/link/ExternalMember.java - a field, a method or a constructor of such a class
- src/main/java/annotate4j/classfile/link/AccessFlags.java - the `ACC_*` flags
- src/main/java/annotate4j/classfile/link/RuntimeView.java - the files a virtual machine may run a multi-release jar with
- src/main/java/annotate4j/classfile/link/EntryInfo.java - what a class file declares
- src/main/java/annotate4j/classfile/link/Supertypes.java - the flags, the superclass and the interfaces of a class as one file declares them
- src/main/java/annotate4j/classfile/link/Resolver.java - the lookup of section 5.4.3 in the hierarchy of a view
- src/main/java/annotate4j/classfile/link/OverrideRules.java - the one rule of section 5.4.5, whether a method can override another
- src/main/java/annotate4j/classfile/link/OverrideContext.java - what the rule of overriding needs to know about the classes
- src/main/java/annotate4j/classfile/link/Resolution.java - what a member reference means in a view
- src/main/java/annotate4j/classfile/link/RefKind.java - field, method or interface method reference
- src/main/java/annotate4j/classfile/link/MemberKey.java - the logical and the physical key of a member
- src/main/java/annotate4j/classfile/link/Declaration.java - a member declared in a file of the space
- src/main/java/annotate4j/classfile/link/LogicalMember.java - a member of the space across its multi-release files
- src/main/java/annotate4j/classfile/link/Invocation.java - an instruction that invokes a method
- src/main/java/annotate4j/classfile/link/Selection.java - what a virtual invocation selects in a view
- src/main/java/annotate4j/classfile/link/UsageIndex.java - the index of what the space names and uses, in one order
- src/main/java/annotate4j/classfile/link/Usage.java - one use of a member
- src/main/java/annotate4j/classfile/link/UsageKind.java - how a place uses a member
- src/main/java/annotate4j/classfile/link/LinkSnapshot.java - the state of every reference, to compare
- src/main/java/annotate4j/classfile/link/SiteRef.java - the coordinates of a place
- src/main/java/annotate4j/classfile/link/ResolutionState.java - the state of a reference
- src/main/java/annotate4j/classfile/link/SelectionState.java - the state of a virtual invocation
- src/main/java/annotate4j/classfile/link/UsageState.java - one use in the snapshot
- src/main/java/annotate4j/classfile/space/ClassSpace.java - `linker()` gives the linker of the current stamp
- src/main/java/annotate4j/classfile/validation/ValidationContext.java - `of(ClassFile)`: the addresses for the linker

### Tests
- src/test/java/annotate4j/classfile/link/SiteTableTest.java - TestNG test: the table field by field, the scope of the self-check, a table without a row, the zero indexes
- src/test/java/annotate4j/classfile/link/ReferenceSiteTest.java - TestNG test: the sites of a compiled class, the addresses through nested structures, the operands of the instructions, the two kinds of a constant of an annotation element, the zero indexes
- src/test/java/annotate4j/classfile/link/RolesTest.java - TestNG test: the roles of the texts of a compiled class and of the shared entries of the fixtures, the consumers of a NameAndType, the uses of a String, the opaque attributes
- src/test/java/annotate4j/classfile/link/ExternalDeclarationProviderTest.java - TestNG test: the platform provider, the constructors, the signature-polymorphic methods, the unknown classes, the arrays, the deterministic provider
- src/test/java/annotate4j/classfile/link/FixedExternals.java - the deterministic provider of the tests
- src/test/java/annotate4j/classfile/link/RuntimeViewTest.java - TestNG test: the views of a multi-release jar built from sources per release, a base caller with a versioned callee, a member that diverges between the versions
- src/test/java/annotate4j/classfile/link/ResolutionTest.java - TestNG test: the rules of the field, method and interface method lookup, candidate sets, signature-polymorphic methods, arrays, and the selection of a virtual invocation
- src/test/java/annotate4j/classfile/tests/corpus/ResolutionCorpusTest.java - TestNG test over the corpus: the four outcomes against the numbers of the audit, every file resolved in every view that selects it, the multi-release members of jackson-core
- src/test/java/annotate4j/classfile/link/UsageIndexTest.java - TestNG test: the mentions of a class against an independent walk and with the suffix form of a signature, the uses of a method declared in an ancestor, annotation elements, an enclosing method, a dynamic call site, the snapshot and its renaming, a file with an unreadable code[]
- src/test/java/annotate4j/classfile/tests/corpus/UsageIndexCorpusTest.java - TestNG test over the corpus: the index is deterministic and agrees with the linker on three artifacts
- src/test/java/annotate4j/classfile/tests/corpus/SiteOracle.java - the independent walk: every index field, structure by structure
- src/test/java/annotate4j/classfile/tests/corpus/LinkerCorpusTest.java - TestNG test over the corpus: the linker over every source, its sites against the oracle, the member names that are strings against the numbers of the audit
- src/test/java/annotate4j/classfile/tests/corpus/LinkerSpaces.java - the class spaces of the corpus, built once per JVM
- src/test/java/annotate4j/classfile/tests/corpus/ResolverConcurrencyTest.java - TestNG test: four threads ask one fresh linker for every file of a space in different orders, without exceptions and with the answers of a sequential run

---

*Last updated: 2026-12-11*
*Areas: annotate4j.classfile.link, annotate4j.classfile.rename, annotate4j.classfile.space, annotate4j.classfile.validation*
