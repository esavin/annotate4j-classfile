# Renaming Design

## Overview

The renaming mechanism of the plan (`classfile-rename-plan.md`, a sibling of the
repository) changes a name at every place the class file format spells it: in the constant
pool entry that names the class, inside the descriptors of the fields and the methods that
have the class as their type, inside the generic signatures, in the name of a method or a
field. The mechanism is built in three layers over the model of
[One Model for Every Version](./01-one-model-for-every-version.md): the class space holds the
files and their classes ([Class Space and Jar Writer](./03-class-space-and-jar-writer.md)),
the reference linker finds every place a name is written
([Reference Linker](./04-reference-linker.md)), and the pool editor applies the change to
the constant pool ([Pool Editor](./05-pool-editor.md)).

This document starts with the texts the layers share (plan tasks 2.1–2.3): the encoding of
the strings of a class file, and the two grammars that say where a class name stands inside
a descriptor and inside a signature. Both grammars are checked over the whole test corpus:
every descriptor and every signature of every corpus file is read and comes back unchanged
from the identity (`src/test/java/annotate4j/classfile/tests/corpus/TextsCorpusTest.java`).
The reference linker has a document of its own
([Reference Linker](./04-reference-linker.md)), and so has the pool editor
([Pool Editor](./05-pool-editor.md)). The rest of the mechanism is described here, as the
plan tasks build it: the `Renamer` with its requests and the edit plan of a set of them
(plan task 5.1).

## Architecture / Components

### Modified UTF-8
**File:** src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java
**Purpose:** read and write the `bytes` of a `CONSTANT_Utf8_info` structure (the JVM
specification, SE 25, section 4.4.7) — the form every name, descriptor and signature of a
class file takes.
**Features:**
- `decode` reads the bytes into a string and never fails on a malformed sequence: the
  largest unusable part of it becomes `U+FFFD`, and whether a constant is well-formed is
  for the validator to report.
- `encode` is the inverse of `decode` for every well-formed string: it writes the same
  bytes as `java.io.DataOutputStream.writeUTF`, without the two-byte length. `U+0000`
  becomes `C0 80`, a character above `U+FFFF` the six bytes of its two surrogate code units.
- `encode` refuses a string that needs more than 65 535 bytes with an
  `IllegalArgumentException`: the `length` of the structure is a `u2`, and a new constant
  the pool editor writes must fit it.
- `byteLength` is the number of bytes the encoding takes, without writing it: the renaming
  asks it of a text it derives and reports `E-UTF8-TOO-LONG` before `encode` would refuse.

**API / Interface:**
```java
public static String decode(byte[] bytes)
public static byte[] encode(String text)
public static int byteLength(String text)
```

### Descriptors
**File:** src/main/java/annotate4j/classfile/utils/Descriptors.java
**Purpose:** find the class names inside a descriptor — the text of a `CONSTANT_Utf8_info`
structure that the `descriptor_index` of a field, a method, a record component, a
`CONSTANT_NameAndType_info` or a `CONSTANT_MethodType_info` points at, the one of a local
variable table row, the `type_index` of an annotation, or the return descriptor of the class
literal of an annotation — and give the descriptor back with other names.
**Features:**
- The names are found by position, by the grammar of the JVM specification, SE 25, section
  4.3: a class type is what stands between `L` and `;` behind as many `[` as the array has
  dimensions, in a parameter list, as a return type. `Lx/La/B;` names `x/La/B` and nothing
  else, whether or not a class `a/B` exists.
- A text is read in one of three forms: a method descriptor
  `( FieldType* ) ( FieldType | V )`; the void descriptor `V`; or a sequence of one or more
  field types — a field descriptor and a return descriptor are such a sequence of one type.
- A binary name follows sections 4.2.1 and 4.2.2: identifiers separated by `/`, each of at
  least one code point and without `.`, `;` and `[`. Anything else — `L` without `;`, an
  unknown character, no return descriptor, `V` where a field type stands — is not read.
- A text that is not read is `Optional.empty()` from both methods, never an empty list with
  the text back: a caller cannot take a broken descriptor for a descriptor without classes,
  and turns it into a diagnostic (`E-UNPARSABLE-TEXT` in the plan).
- `rewrite` gives the very text back when no name changed. The operator receives the binary
  names in their order and must give back names a descriptor can spell: `null` is a
  `NullPointerException`, an unspellable name an `IllegalArgumentException`.
- The utility reads positions and does not judge a text: which form a site may hold is for
  the site to say, and whether a text is what the specification asks for is for the validator
  to report.

**API / Interface:**
```java
public static Optional<List<String>> classNames(String descriptor)
public static Optional<String> rewrite(String descriptor, UnaryOperator<String> classNames)
```

### Signatures
**File:** src/main/java/annotate4j/classfile/utils/Signatures.java
**Purpose:** find the class names inside a signature — the text of a `CONSTANT_Utf8_info`
structure that the `signature_index` of a `Signature` attribute, on a class, a field, a
method or a record component, or of a local variable type table row points at — and rewrite
the signature with other names.
**Features:**
- The text is read by a recursive descent over the grammar of the JVM specification, SE 25,
  section 4.7.9.1. The first characters say which signature it is: a method signature starts
  with `(` or with its type parameters, a class signature with `L` or with its type
  parameters, and the signature of a field, of a local variable or of a record component is
  one reference type signature.
- A class type signature is read as one binary name, the way the section maps it to the
  class it denotes: every suffix after a dot is joined with `$`, the type arguments are
  erased. `Lpkg/Outer<TT;>.Inner;` names `pkg/Outer$Inner` and `Lpkg/Outer$Entry.1;` names
  `pkg/Outer$Entry$1`; a type variable names nothing.
- The names are given in the order in which the class types start in the text: a class type
  before the class types of its type arguments.
- A class type that is renamed is printed in the binary form of its new name with its own
  type arguments, without the ones of its outer classes: `Lpkg/Outer<Lo/x/D;>.Inner<Le/y/F;>;`
  with `pkg/Outer$Inner` renamed to `b/In` becomes `Lb/In<Le/y/F;>;`.
- A class type of which only an outer class was renamed keeps its name and is printed in the
  binary form of that name: `Lpkg/Outer<TT;>.Inner;` with `pkg/Outer` renamed becomes
  `Lpkg/Outer$Inner;`.
- A class type that keeps its name and its outer classes stays as it was written; only the
  class types inside its type arguments are rewritten in place.
- The operator receives the full binary name of a class type and then the binary name of
  every outer class its suffix form names; it must give back names a signature can spell:
  identifiers without `. ; [ < > :`.
- An identifier of the grammar has at least one code point and none of `. ; [ / < > :`. A
  text the grammar does not read is `Optional.empty()` from both methods — a type argument
  list without an argument, a class signature without its superclass, a method signature
  without its result, an array in a throws clause.

**API / Interface:**
```java
public static Optional<List<String>> classNames(String signature)
public static Optional<String> rewrite(String signature, UnaryOperator<String> classNames)
```

### Renamer — the entry point of the renaming
**File:** src/main/java/annotate4j/classfile/rename/Renamer.java
**Purpose:** one object holds the requests made against one state of a class space;
`check()` reports what the set would do and changes nothing, `apply()` makes the renaming,
all of it or nothing.
**Features:**
- `renameClass(oldName, newName)` and `renamePackage(oldPackage, newPackage)` note a
  request; a request `old == new` is not a request.
- The set is bound to the version stamp of the space at its first request. A later
  request, `check()` and `apply()` compare the stamp of the space with it and throw an
  `IllegalStateException` when the space changed by another hand in between.
- `check()` builds the plan of the set once for the stamp and keeps it; `apply()` at the
  same stamp uses that plan. A new request drops the plan.
- `apply()` refuses a set with an error — the report says why and the requests stay —,
  and otherwise performs the plan: every changed file through a pool editor of its own,
  and only when every file is done the entries are marked as changed with the space and
  the nodes are renamed with `ClassSpace.renameNode(String, String)`. Then the requests
  are consumed and the renamer takes the next ones against the new state.
- A failure while a file is applied takes the changes of every file back, from the last
  file to the first, with the undo log of the editors (`PoolEditor.undo()`), and throws
  the failure on: the stamp of the space and the flag of every entry were not touched yet.
- The constructor without a provider reads the classes outside the space through the
  linker of the space — the platform of the running virtual machine —; the constructor
  with an `ExternalDeclarationProvider` builds a linker of its own with that provider.

**API / Interface:**
```java
public Renamer(ClassSpace space, RenameOptions options)
public Renamer(ClassSpace space, RenameOptions options, ExternalDeclarationProvider externals)
public Renamer renameClass(String oldName, String newName)
public Renamer renamePackage(String oldPackage, String newPackage)
public RenameReport check()
public RenameReport apply()
```

### Request and Requests — the set of requests and its resolution
**File:** src/main/java/annotate4j/classfile/rename/Request.java, src/main/java/annotate4j/classfile/rename/Requests.java
**Purpose:** a request is a class with its new binary name or a package with its new one;
`Requests.resolve` turns the requests of a set into the final names of the classes, read
against the space the requests were made against.
**Features:**
- A package request covers every class whose binary name is the package followed by a
  slash and the rest of the name — the classes of the packages below it among them —; the
  empty package is the package of the classes without a slash. `renamePackage("com/x",
  "p")` makes `p/A` of `com/x/A` and `p/sub/B` of `com/x/sub/B`; a package the space
  holds no class of is `E-UNKNOWN-TARGET`.
- The first request for a class is the one the report follows; a second that asks another
  name is `E-REQUEST-CONFLICT`. A class or a package the space does not hold is
  `E-UNKNOWN-TARGET`.
- A new name that is the name of a node of the space is `E-NAME-TAKEN`, whether or not
  that class is renamed by the same set: a chain `A → B, B → C` and a cycle
  `A → B, B → A` are refused this way, and no request is ever applied to the result of
  another. Two classes that would end under one name are `E-NAME-TAKEN` too.
- The final names come out in the order of the nodes of the space, whatever the order of
  the requests, as a `ClassRenames` (src/main/java/annotate4j/classfile/rename/ClassRenames.java):
  the old name to the new one, with the way back.
- A request is refused before anything is planned when its target is not a class of the
  space (`E-UNKNOWN-TARGET`), when its target is a module descriptor
  (`E-RESERVED-NAME`, decision D22) or when its new name is not a binary name a class
  file can spell (`E-NAME-INVALID`, by `BinaryNames`).

### BinaryNames — what a new name must be
**File:** src/main/java/annotate4j/classfile/rename/BinaryNames.java
**Purpose:** the rule of sections 4.2.1 and 4.2.2 of the specification as the mechanism
applies it to a new name, with the two the mechanism adds.
**Features:**
- Identifiers separated by `/`, each of at least one code point and without `.`, `;`
  and `[`; without `<`, `>` and `:` too, which a signature can not spell inside an
  identifier.
- Not under `java/`: the packages of the platform are not the mechanism's to fill. Not
  under `META-INF/versions/`: the canonical path of such a name is the path of a versioned
  file of a multi-release jar.
- At most 65 535 bytes in modified UTF-8 (`ModifiedUtf8.byteLength`).
- A package is a binary name that may be empty — the default package.
- The problem says which rule the name breaks, and the report shows it with the request.

### LookedUpByName — what is found by its name outside the class files
**File:** src/main/java/annotate4j/classfile/rename/LookedUpByName.java
**Purpose:** decision D21 of the plan: a class that implements `java/io/Serializable` or
`java/io/Externalizable` is renamed with `W-LOOKED-UP-BY-NAME`.
**Features:**
- The ancestors are walked from the class through every file of it in the space (a class
  of a multi-release jar may implement the interface in one version and inherit it in
  another) and through the classes the provider of external declarations knows, as one
  hierarchy; a class nobody knows ends a branch.
- The warning names the interface and the class that declares it on the way — the class
  itself, an ancestor of the space, or `java/util/ArrayList` for a class that extends it.

### EditPlan — the plan of a set
**File:** src/main/java/annotate4j/classfile/rename/EditPlan.java
**Purpose:** everything a set changes, computed before the first mutation: the final names
of the classes, a `FilePlan` for every class file the set touches, and the report.
**Features:**
- `EditPlan.build(linker, requests)` resolves the requests, lists the renamings of the
  classes in the order of the nodes, and — when the requests themselves are not at fault —
  plans every class file of the space in the order of the entries; a file nothing changes
  gets no plan and is written from its original bytes. Then it checks the room of every
  pool of every planned file and the paths of the output.
- The plan names a site by its position among the sites of its file and never by an object
  of the model, so that one and the same plan is applied to the model of the space and to
  a copy of it.
- **The planning of a file is not one pass.** (1) Every site that reads a text as a type —
  `CLASS_NAME`, `DESCRIPTOR` or `SIGNATURE` — says what text it wants (`Texts.wish`). (2)
  Every entry is decided on what its sites want: in place when all its type sites want one
  text, nothing else reads it and the file has no attribute the specification does not
  define (`FileSites.editableInPlace(int)`); by copies otherwise. (3) The copies are
  interned into the final state of the pool. (4) The pool is checked for room, and the
  paths of the output are checked.
- Not one index moves. A text changed in place is written with `PoolEditor.setText`; a
  class entry is pointed at the entry of a name with `PoolEditor.setClassName`; a site of
  a descriptor or a signature with `PoolEditor.redirect`.
- The decisions are made on the final state of the pool, through the `VirtualPool` of the
  file: an entry changed in place is found under its new text and under no other from then
  on, and a site wanting a text is pointed at an entry whose final text is that text —
  never at an entry that is about to say something else. A class entry whose name a string
  constant shares is pointed at the entry another class entry changed in place, when both
  name one class: the pool gains nothing.
- A pool that would hold more than `PoolEditor.MAX_POSITIONS` entries is `E-POOL-OVERFLOW`
  at the file; a path of the output that another entry keeps is `E-NAME-TAKEN` with the
  address of both entries, and a path that reads back as a file of another multi-release
  version (`MultiReleasePaths.classVersion`) is `E-NAME-INVALID`.

### Texts — what a type site is to say
**File:** src/main/java/annotate4j/classfile/rename/Texts.java
**Purpose:** the text a site that reads an entry as a type is to hold after the renaming,
with the renamed classes written into it by the grammar of its kind.
**Features:**
- A `CLASS_NAME` site — the `name_index` of a `CONSTANT_Class_info` — names a class by its
  binary name or by the descriptor of an array of it: the binary name is replaced, the
  descriptor of the array is rewritten by `Descriptors.rewrite`.
- A `DESCRIPTOR` site is rewritten by `Descriptors.rewrite`, a `SIGNATURE` site by
  `Signatures.rewrite`; a text that names no renamed class keeps its text, whatever its
  grammar makes of it.
- A text a grammar does not read is a wish without a text: nothing may be assumed of the
  entry, which is copied for the sites whose text could be read.
- A derived text that needs more than 65 535 bytes (`ModifiedUtf8.byteLength`) is
  `E-UTF8-TOO-LONG` at the site and is left out of the plan: the error blocks the set.
- A signature is rewritten when any class its operator receives is renamed — the full
  binary name of a class type, or an outer class its suffix form names: the suffix form
  `Lpkg/Outer<TT;>.Inner;` is rewritten when `pkg/Outer` alone is renamed, to
  `Lpkg/Outer$Inner;`.

### InnerNames — the simple name of a row of the InnerClasses attribute
**File:** src/main/java/annotate4j/classfile/rename/InnerNames.java
**Purpose:** the `inner_name_index` of a row of the `InnerClasses` attribute (section
4.7.34 of the specification) gives a nested class its simple name; a renamed class gets
its new one.
**Features:**
- The last segment of the new binary name after `/`, then the suffix after its last `$`.
- When the own part of the binary name did not change — the package or the outer class
  did —, the row keeps the inner name it had: the simple name of `Outer$Inner` is `Inner`
  whatever package or outer class it moves to.
- A local class is written `Outer$1Local` by javac and named `Local` in its row; when the
  own name changes, the leading number of the new name is dropped the same way
  (`Outer$7Local` is named `Local`). A member class whose name itself starts with digits
  (`Outer$2Times`) is not a local class, and its digits stay.
- An anonymous class has no inner name: its row keeps the index 0, whatever it is
  renamed to.
- The row is pointed at the entry of the new simple name with `PoolEditor.redirect`; the
  entry of the old one stays for the rows of other classes and for whatever else reads it.

### Hierarchy — the classes of a world
**File:** src/main/java/annotate4j/classfile/rename/Hierarchy.java
**Purpose:** the classes of one runtime view under one naming of them: the space as it is
(the world before a renaming), or as the set of renames would name it (the world after).
A relation that depends on packages is computed in both worlds by one and the same code;
only the names and the packages differ.
**Features:**
- A type is known or unknown, with its flags, whether it is an interface, its superclass
  and its interfaces, its nest host, the members of its nest, the classes it permits and
  the flags of the members it declares; an internal type is read from the file the view
  selects for it, or from its lowest file when the view has none, an external one from
  the provider of external declarations. An array type is a class that implements
  `Cloneable` and `Serializable`.
- `subtype(sub, sup)`, `ancestors(name)` and `parents(name)` walk the superclass and the
  interfaces as far as the world knows them; `samePackage(one, two)` compares run-time
  packages.
- The hierarchy is an `OverrideContext`: the rule of section 5.4.5 (`OverrideRules`) is
  asked of it in the spelling of its world.

### PackageChange — the checks of a change of package
**File:** src/main/java/annotate4j/classfile/rename/PackageChange.java
**Purpose:** section 4.4.4 of the plan. Every relation that a change of package can
break is computed in the world before and in the world after the renaming; what held
before and does not hold after is an error at the place that loses it.
**Features:**
- **Access to classes** (5.4.4): every class entry that a field, a member reference or an
  instruction of a file names must stay public or of the run-time package of the file.
  An entry only an attribute names is not resolved for the file and is not an access.
- **Access to members** (5.4.4): every member reference of every file in every view that
  selects the file; public members are accessible everywhere, private ones are a question
  of the nest, protected ones need the subclass and — for a member that is not static —
  the class the reference names to be the referring class, a subclass or a superclass of
  it; members with default access need one run-time package.
- **The protected check of the verifier** (4.10.1.8): a `getfield`, `putfield` or
  `invokevirtual` of a protected member that the renaming makes cross-package, reached
  through the declaring class itself, is refused: the object on the stack must be of the
  referring class, which the bytes prove only when the reference names the referring
  class or a subclass of it.
- **Method handles** (5.4.3.5): for every method handle of every file, in every view,
  the constraints of its kind — `REF_invokeSpecial` names the current class, a
  superclass, a direct superinterface or `Object`; `REF_newInvokeSpecial` resolves to a
  constructor of the class it names, of the run-time package of the current class when
  it is protected; a protected member of `REF_getField`, `REF_putField` or
  `REF_invokeVirtual` names, from another package, the current class or a subclass of it.
- **Nests** (5.4.4): the host a file names and every member it lists must stay of the
  run-time package of the file; the pair of a host and a member that names it is
  reported once, at the member's `NestHost`.
- **Sealed classes** (5.3.5): a direct subclass or subinterface with default access of a
  sealed class of the space must stay of its run-time package; a public one is checked by
  module and package, which the renaming keeps.
- **Overriding** (5.4.5): every instance method that is not private of every class of
  every view, against every ancestor that declares it with default access — only such a
  method can begin or end being overridden by a move —, with `OverrideRules.canOverride`
  asked of both worlds; a difference is `E-OVERRIDE-CHANGED` at the method.
- **The unknown outside**: a class that changes its package and depends on a class the
  provider does not know — one it names in a package it leaves or enters, one it extends
  while it has default access, one it permits as its subclass, one it shares a nest with
  — is `W-EXTERNAL-UNKNOWN` at the place, or an error with `strictExternal(true)`.
- **When the packages keep to themselves.** When the renaming gives every package one new
  name and merges no two packages, two classes of the space are of one run-time package
  after the renaming exactly when they were before, and the relations among the classes
  of the space are what they were: only the references to the outside are checked.

### Members — the requests of the members and their checks

`Members` resolves the member requests into the final names (plan task 6.1): the logical
member the request names, the family the closure brings, and what the plan refuses —
a reserved name, the name and descriptor of a member of the same class
(`E-NAME-TAKEN`), of an ancestor or a descendant (`E-NAME-TAKEN-IN-HIERARCHY`), the
override of a method of the space's outside (`E-EXTERNAL-OVERRIDE`), the unknown outside
(`W-EXTERNAL-UNKNOWN`), and the conflict of two requests. `MemberRenames` holds the final
names: the name of every member of every family, by its logical key; the name of every
member one file of a multi-release class renames, by its physical key; and the name every
resolution of every reference of the space takes — by the place of the reference and the
runtime of the view that resolved it, for the views of a physically renamed member take
different names.

### Texts of the members — what the sites of the names want

The plan wishes the name of every declaration the set renames, of every element of an
annotation whose method is renamed, of every row of the `Record` attribute and of every
parameter of the canonical constructor of a renamed record component, and of every
`CONSTANT_NameAndType_info` entry whose consumers agree on one final name. An entry whose
consumers disagree is copied: every consumer that follows the rename is pointed at
a copy of the entry with the final name and the final descriptor, and the others keep the
original. An entry is changed in place only when every reader of it wants one text — the
same rule the texts of the types follow, with the names of the members among the roles
that may be edited in place. The call site of the `LambdaMetafactory` is matched by the
pair of the name it spells and the method type of the first argument of its bootstrap
(`Lambdas`), and follows the rename of the interface method that is its SAM; a bootstrap
of the metafactory that the mechanism can not read, at a call site that names a renamed
member, is `E-BOOTSTRAP-UNSUPPORTED`. The list of the names of the components of a record
that the `ObjectMethods` bootstrap reads is pointed at a copy with the new names, and
a string an `ldc` loads stays.

### Rehearsal — the final state, before the first change
**File:** src/main/java/annotate4j/classfile/rename/Rehearsal.java
**Purpose:** the post-link invariant of section 4.4.6 of the plan. Before the first model
of the space is changed, the plan is applied to copies of the class files it changes,
the copies are put in a staging space of their own — with `ClassSpace.addClass(binaryName,
version, file)`, one file per multi-release version — next to the models of the files the
plan does not change, which are only read; the staging space is linked with the provider
of external declarations of the real one, and its snapshot is compared with the expected
state.
**Features:**
- The expected state is the snapshot of the space as it is (`Linker.snapshot()`), mapped
  through the final names with `LinkSnapshot.renamed`: every class to the name it gets,
  and every member to its owner under the new name with the renamed classes written into
  its descriptor — an owner that is an array type (`[].clone()`, the reference javac
  writes for the values of an enumeration) among them.
- A reference that resolves to another declaration than expected, or to none, is
  `E-RESOLUTION-CHANGED`; a candidate set that is not kept whole is
  `E-AMBIGUOUS-RESOLUTION`; a virtual invocation that selects another method on a
  run-time class of the space is `E-SELECTION-CHANGED`; a use that is not among the uses
  of the final state is named by its kind. The address of a place is the address it had
  before the renaming.
- The states are compared as sets keyed by file, site and runtime: the order of two
  snapshots may differ where a name is part of the order.
- A plan with an error is not rehearsed: nothing of it is applied.

### StringConstants — the constants that spell an old name
**File:** src/main/java/annotate4j/classfile/rename/StringConstants.java
**Purpose:** plan task 5.6 and decision D12 of the plan. A string constant is not a
reference the format knows; whether it names a class is a question of the code that reads
it. The constant is left and reported, or — with `adaptClassStrings(true)` — adapted in
the form it was written in.
**Features:**
- A site of the kind `STRING` — the `string_index` of a `CONSTANT_String_info` — whose
  entry spells an old binary name, or the same name with dots, is an ordinary constant
  when nothing that reads it says otherwise: `W-STRING-OLD-NAME` at its first use, or
  the site pointed at the entry of the new text — binary stays binary, dotted stays
  dotted — through the `VirtualPool`, so that a constant that shares its entry with the
  name of the class is adapted through a copy.
- An enumeration is a file with `ACC_ENUM` or `java/lang/Enum` as its superclass. A
  constant its initializer loads with `ldc` is the name of a constant of the enumeration
  (`Enum.name()` gives it back) and is never adapted; when the initializer can not be
  decoded, no constant of the file is adapted and every constant that spells an old name
  is reported.
- The list of the names of the components of a record is the first string after the first
  class among the arguments of a bootstrap method whose handle is
  `java/lang/runtime/ObjectMethods.bootstrap`: javac of JDK 17 writes the bootstrap with
  six arguments (the lookup, the name and the `MethodType` of the call site among them)
  and javac of JDK 25 with three (and a `TypeDescriptor`), and the list stands in the same
  place in both. It is never adapted; when a literal of the file shares the entry with it
  (`ldc` in a method), every bootstrap argument that points at the entry is pointed at a
  copy that keeps the old text (`PoolEditor.copyString`), and the literal is adapted.
- A site of the kind `ANNOTATION_STRING` is reported and never adapted.
- The adaptations are listed as changes of the kind `STRING`, by the text before and after.

### ResourceWarnings — what is left outside the class files
**File:** src/main/java/annotate4j/classfile/rename/ResourceWarnings.java
**Purpose:** section 4.7 of the plan. Every entry of the space that is not a class file
is inspected for the old names, by its own rule when it has one, and nothing is
rewritten.
**Features:**
- `META-INF/MANIFEST.MF` is read with `java.util.jar.Manifest`: `Main-Class` is
  `W-MANIFEST-MAIN-CLASS`, any other attribute of the main section or of an entry that
  names a class is `W-MANIFEST-REFERENCE`; the class is named as the attribute spells it
  and as the renaming renames it. A manifest that can not be read is
  `W-UNPARSABLE-TEXT` and is scanned like any resource.
- `META-INF/services/<service>`: the name of the file is `W-SERVICE-FILE` when it names a
  class; a line of the content (not a comment, not blank) is `W-SERVICE-FILE` when it
  names one.
- Any other resource: its bytes are read as ISO-8859-1 — every byte is a character, so a
  name written in ASCII is found in a binary resource too — and, when the bytes are text
  in UTF-8, as UTF-8. A token is a maximal run of letters, digits, `_`, `$`, `.`, `/` and
  `\`; a token is a class when it is an old binary name, an old dotted name, or an old
  binary name behind an `L`. In a module file of Kotlin a class is also a simple name
  that follows its package, since such a file lists the classes of a package that way;
  the rule is applied to that kind of file only, since a package followed by a word that
  happens to be a simple name (`com.fasterxml.jackson.core` followed by `Version` in a
  `pom.xml`) is not a class.
- The package directives of every module descriptor — `exports`, `opens`,
  `ModulePackages` — are `W-MODULE-DESCRIPTOR` when a class of the space leaves their
  package for another or enters it; a rename inside the package is not reported.
- A changed versioned class file behind a manifest that does not say
  `Multi-Release: true` (`MultiReleaseManifest.isMultiRelease`) is `W-MR-MANIFEST`.

### RenameOracles — the checks of a result
**File:** src/main/java/annotate4j/classfile/rename/RenameOracles.java
**Purpose:** the independent checks of the result of a renaming (plan task 5.7): they
read the jar the renaming wrote and nothing of the plan. Main code, because
`RenameSweep classes` asks the same questions as the corpus tests. The six oracles are
described with the corpus ([Test Corpus](./02-test-corpus.md)).
**Features:**
- `baseline(space)` and `state(space, newToOld)`: the violations of every class file
  as `(rule, severity, address, message)`, the second with the new names written back to
  the old ones; `newViolations(baseline, state)` gives every violation that is new, that
  is gone, and every file that is not there any more or was not there.
- `staleTypes(space, classes)`: every place the linker finds that names a class by its
  old name; `referencesOutside(space, classes)`: every class entry that names a class
  of the jar by its old name, or by its new name without the class being in the space.
- `redumpDifferences(space)`: every class file that is not written again as it was read.
- `initializationFailures(jar, classes)`: the classes a loader over the jar with the
  platform as its parent can not load, verify or initialize, with the kind of the failure.
- `postLinkDifferences(expected, found)`: the differences between the snapshot the
  renaming expects and the snapshot of the linker built after the application.

### What a changed file can not tell
- **An attribute the specification does not define** (`W-OPAQUE-ATTRIBUTE`) may read any
  text of the pool with indexes of its own. Nothing of such a file is changed in place
  (`FileSites.editableInPlace(int)` is false for every entry of the file): the sites that
  read a text as a type are pointed at copies. When the plan changes the file, every such
  attribute is reported.
- **A text of a type site a grammar does not read** can not be rewritten, and whether it
  names a renamed class can not be told. Its entry is never changed in place. When the
  plan changes the file for other sites, the text is `E-UNPARSABLE-TEXT` at its site and
  the set is refused; a file the plan does not change is left alone with its unreadable
  texts — the guarantee that no old name is read as a type is made for parsed texts.

### FilePlan and VirtualPool — the change of one class file
**File:** src/main/java/annotate4j/classfile/rename/FilePlan.java, src/main/java/annotate4j/classfile/rename/VirtualPool.java
**Purpose:** what the plan changes in one class file and how many entries its pool gains.
**Features:**
- A `FilePlan` holds the texts changed in place, by the index of their entry, and the
  sites to write, in the order of the file; `apply(editor, sites)` makes the changes with
  the editor of the pool of the model the sites belong to: the texts in place first, by
  ascending index, then the sites.
- A `VirtualPool` is the pool as the plan leaves it: the final text of every `Utf8` entry
  and the entries the plan adds. `need(text)` gives the entry a site wanting the text is
  pointed at — the first whose final text is the text, or the next position of the pool —
  and `additions()` counts what the pool gains, so that the plan knows before the first
  byte changes whether the pool can hold it.
- The pool editor adds the entries of a set in the order of their first need, the order
  the virtual pool gives them their positions in: the positions of the plan are the ones
  the editor gives.

## Design Decisions

- **The JDK is the oracle of the encoding.** `DataOutputStream.writeUTF` writes exactly the
  format of section 4.4.7, and the test compares the encoder with it on thousands of random
  strings rather than with byte arrays written by hand.
- **An isolated surrogate is encoded, not refused.** A string that is not well-formed UTF-16
  — one surrogate code unit without its pair — is written as three bytes, as `writeUTF`
  writes it. The decoder makes `U+FFFD` of such bytes on purpose, so `decode(encode(s))` is
  `s` for a well-formed string only; the class file format defines no meaning for a lone
  surrogate.
- **The limit is checked before a byte is written.** One pass counts the bytes and refuses
  the string over the limit; the second fills an array of exactly that size.
- **The letter `L` is not a marker.** The audit of the renaming plan (its section 3.2,
  observation 2) tried to find class types by the characters allowed before an `L` and missed
  three kinds of them: a type after a primitive (`ZL…;`), a type after the formal type
  parameters of a signature (`>L…;`), and the suffix form of a nested class. Only the
  position in the grammar was exact. `Descriptors` and `Signatures` therefore read the text
  from its first character and never search.
- **A text that is not read is empty, not unchanged.** The result is an `Optional`, so a
  caller that has a broken descriptor or signature cannot take it for one without classes;
  the plan turns the empty result into `E-UNPARSABLE-TEXT` for a text a rewrite needs, and
  into `W-UNPARSABLE-TEXT` for a text it only inspects.
- **The older type utilities are not reused.** `TypeDecoder` and `TypeListIterator` print
  types for the `toString()` methods of the model; they are heuristics without a position in
  the grammar and without a diagnostic, and a utility of the renaming must say exactly what
  it read and where.
- **A nested class is renamed only when it is named.** The binary name of an inner class
  contains the name of its outer class, and they are two classes: renaming `pkg/Outer` leaves
  `pkg/Outer$Inner` what it is. A signature written in the suffix form names the outer class
  on its own, with type arguments — so when the outer class is renamed, the class type is
  rewritten to the binary form of the inner class, otherwise the text would go on naming
  a class that no longer has that name.
- **The binary form carries only the own type arguments.** A class type printed as
  `L<binary name><own arguments>;` has no place for the type arguments of its outer classes;
  they are dropped. The result is a rawer signature of the same class — valid, with less
  information — where keeping the suffix form would keep the old name.
- **A stale set is an exception, not a report.** When the space changed by another hand
  between a request and `check()` or `apply()`, the names of the requests were read
  against a state that is no more: the renamer throws an `IllegalStateException` naming
  both stamps — at the request made after the change, at `check()` and at `apply()` —
  rather than reporting a problem of a request the user did not make against that state.
  The set belongs to a new `Renamer`; nothing is applied.
- **The requests are consumed by a successful application only.** A set with an error
  keeps its requests, so that the report can be asked for again; a successful `apply()`
  clears them and the renamer takes the next set against the new state.
- **The stamp moves after the last file, not during the first.** The application marks
  every changed entry and renames every node only when every pool editor is done: a
  failure on the way finds the stamp of the space and the flag of every entry as they
  were, and the undo log of the editors restores the models object by object (decision
  D18 of the plan).
- **A plan names sites by position.** The rehearsal of the final state applies the plan
  to a copy of a model; objects of the model would belong to the original only. The
  position among the sites of a file is the same in a copy: the walk follows the types of
  the model and the order of the fields, and the texts of the pool do not move a site.
- **The taken names are judged against the original space.** Allowing `A → B` together
  with `B → C` would be a swap the files could not be written consistently in one pass
  without a temporary name, and the plan refuses it conservatively (section 4.6 of the
  plan): a name is taken if the space the requests were made against holds it, whether or
  not its owner is renamed by the same set.
- **A name under `META-INF/versions/` is refused as a name, and checked again as a
  path.** The canonical path of a class named `META-INF/versions/9/X` reads back as the
  file of version 9 of its class; refusing the name at the request gives the reason where
  the user looks for it, and the preflight of the output paths (through
  `MultiReleasePaths.classVersion`) catches what a rule of names does not foresee.
- **The target is looked at before the name.** A request for a class the space does not
  hold, or for a module, says so whatever the new name is: the user reads the first
  reason, and it is about the thing the request names.
- **The two worlds are compared, not simulated.** To know whether an access holds after
  the renaming the mechanism does not change a model and ask the linker again: it reads
  the same declarations under the new names, in a `Hierarchy` of the world after, and asks
  one and the same rule of both worlds. Only the names and the packages differ between
  them, so a difference is a difference of packages.
- **A map of packages that keeps them apart proves the relations of the space.** A
  prefix in front of every package changes the package of every class, and no relation
  between two classes of the space with it; checking every reference of a corpus again
  would cost minutes to find nothing. The mechanism tells the case by the map alone —
  every old package goes to one new package, and no two old packages go to one.
- **An entry an attribute names is not an access.** A `CONSTANT_Class_info` that only
  `PermittedSubclasses`, `NestMembers` or `InnerClasses` names is not resolved for the
  file that holds the attribute: a sealed class may list a subclass of another package
  that is not public — the subclass is checked where it extends, at its own file.
- **The rule of the verifier is proven or refused.** The mechanism does not follow the
  stack. When a renaming makes a protected member of a superclass cross-package for a
  `getfield`, `putfield` or `invokevirtual` through the declaring class, it refuses; the
  bytes prove the object on the stack to be of the referring class only when the
  reference names the referring class or a subclass of it.
- **The final state is rehearsed on copies, not simulated.** To ask whether a reference
  still resolves as it should, the mechanism does not write a second resolver that maps
  names: it applies the plan to copies of the files, the way the application will apply
  it to the models, and asks the real linker what the result means. The oracle is thereby
  independent of every rule the plan computes before it — the tests take one change out
  of a plan and see it red — and it found its first defect on its first run over a real
  jar: the reference `[LNodeId;.clone()` of an enumeration, whose owner is an array type
  the expected state did not map.
- **The staging space borrows what it does not change.** The models of the files the
  plan does not change are read by the linker of the staging space and are not copied:
  the linker changes nothing, and the copies of the changed files are loaded from their
  bytes, so the rehearsal changes no model of the space and not its stamp.
- **A string is adapted in the form it was written in, and never when a program reads
  it as something else.** `Class.forName` takes the dotted name and a resource loader
  may take the binary one; the constant is the user's text, and the mechanism changes
  the class in it and nothing else. The name of a constant of an enumeration and the
  list of the names of the components of a record are read by the platform as names of
  members, not of classes: adapting them would break `Enum.name()`, `valueOf`,
  `toString` and `equals` of a record, which the tests run in a loader of their own.
- **The bootstrap of ObjectMethods is recognized by where its list of names stands, not
  by an argument number.** JDK 25's javac writes it with three static arguments and
  `TypeDescriptor` where JDK 17's writes six with `MethodType`; the first string after
  the class of the record is the list in both.
- **The places of the snapshot do not move when the pool grows.** The rehearsal compares
  the state of every reference before and after a renaming by `SiteRef`, and a renaming
  that adds entries to the end of a pool would move every site after the pool if the
  number of a site were its raw position. The sites of the pool entries keep their
  numbers and the sites after the pool are numbered down from the largest `int`; the
  order of the walk stays. The defect was found by the rehearsal on a record whose
  bootstrap method got a copy.
- **The serializable classes are found through the provider too.** A class of the space
  extends classes of a library the provider may not know; when the provider knows them
  (`java/util/ArrayList` implements `Serializable` through its interfaces), the warning
  is exact, and when it does not, the branch ends and nothing is claimed.

## Source Files

- src/main/java/annotate4j/classfile/rename/Renamer.java - the renaming mechanism: the requests, `check()`, `apply()`
- src/main/java/annotate4j/classfile/rename/Request.java - a request of a set: a class or a package
- src/main/java/annotate4j/classfile/rename/Requests.java - the resolution of the requests into the final names of the classes
- src/main/java/annotate4j/classfile/rename/BinaryNames.java - what a new name must be to be written into a class file
- src/main/java/annotate4j/classfile/rename/LookedUpByName.java - whether a class implements `Serializable` or `Externalizable`
- src/main/java/annotate4j/classfile/rename/ClassRenames.java - the final names of the classes of a set
- src/main/java/annotate4j/classfile/rename/Hierarchy.java - the classes of one runtime view under one naming of them
- src/main/java/annotate4j/classfile/rename/PackageChange.java - the checks of a change of package
- src/main/java/annotate4j/classfile/rename/Rehearsal.java - the final state rehearsed on copies of the changed files and linked
- src/main/java/annotate4j/classfile/rename/Members.java - the resolution of the member requests and the checks
- src/main/java/annotate4j/classfile/rename/MemberRenames.java - the final names of the members and of the references
- src/main/java/annotate4j/classfile/rename/Families.java - the closure of the override and of the selection
- src/main/java/annotate4j/classfile/rename/Lambdas.java - the bootstrap methods of the lambdas and of the records
- src/main/java/annotate4j/classfile/rename/StringConstants.java - the string constants that spell an old name
- src/main/java/annotate4j/classfile/rename/ResourceWarnings.java - what is left outside the class files and reported
- src/main/java/annotate4j/classfile/space/MultiReleaseManifest.java - whether the manifest makes the jar multi-release
- src/main/java/annotate4j/classfile/rename/RenameOracles.java - the oracles of a renaming over the written jar
- src/main/java/annotate4j/classfile/link/OverrideRules.java - the one rule of section 5.4.5
- src/main/java/annotate4j/classfile/link/OverrideContext.java - what the rule of overriding asks of the classes
- src/main/java/annotate4j/classfile/rename/EditPlan.java - the plan of a set of requests
- src/main/java/annotate4j/classfile/rename/FilePlan.java - the change of one class file
- src/main/java/annotate4j/classfile/rename/Texts.java - what a site that reads a text as a type is to say
- src/main/java/annotate4j/classfile/rename/InnerNames.java - the simple name a row of the `InnerClasses` attribute gives a renamed nested class
- src/main/java/annotate4j/classfile/rename/VirtualPool.java - the constant pool of a class file as the plan leaves it
- src/main/java/annotate4j/classfile/rename/RenameOptions.java - the options of the renaming
- src/main/java/annotate4j/classfile/rename/RenameReport.java - the report of a set of requests
- src/main/java/annotate4j/classfile/rename/RenameChange.java - one renaming the set makes
- src/main/java/annotate4j/classfile/rename/RenameProblem.java - one problem of the renaming
- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the modified UTF-8 of section 4.4.7, decoding and encoding
- src/main/java/annotate4j/classfile/utils/Descriptors.java - the class names inside a descriptor, by the grammar of section 4.3
- src/main/java/annotate4j/classfile/utils/Signatures.java - the class names inside a signature, by the grammar of section 4.7.9.1
- src/test/java/annotate4j/classfile/rename/RenamerTest.java - TestNG test: the frame of the mechanism and its requests
- src/test/java/annotate4j/classfile/rename/EditPlanTest.java - TestNG test: the texts, in place or by a copy, the limit of a pool and of a text, the paths of the output, the undo log
- src/test/java/annotate4j/classfile/rename/ClassRenameTest.java - TestNG test: the `InnerClasses` attribute, arrays and class literals of annotations, a shared string constant, the suffix form of a signature, an untouched file, an opaque attribute, an unreadable text
- src/test/java/annotate4j/classfile/rename/ClassNameRulesTest.java - TestNG test: the names a request may ask for, a module as a target, a serializable class
- src/test/java/annotate4j/classfile/rename/PackageChangeTest.java - TestNG test: the change of a package
- src/test/java/annotate4j/classfile/rename/RehearsalTest.java - TestNG test: the rehearsal of the final state
- src/test/java/annotate4j/classfile/rename/PackageRenameTest.java - TestNG test: the request that renames a package
- src/test/java/annotate4j/classfile/rename/WarningsTest.java - TestNG test: the string constants and everything left outside the class files
- src/test/java/annotate4j/classfile/rename/RenameOraclesTest.java - TestNG test: the oracles over the written jar
- src/test/java/annotate4j/classfile/tests/corpus/ResourceWarningsCorpusTest.java - TestNG test over the corpus: the resources of jackson-core and kotlin-stdlib
- src/test/java/annotate4j/classfile/space/ClassSpaceVersionedModelTest.java - TestNG test: a class file of a multi-release version added by hand
- src/test/java/annotate4j/classfile/tests/corpus/PackageChangeCorpusTest.java - TestNG test over the corpus: one class of commons-lang3 does not move away, the whole package does
- src/test/java/annotate4j/classfile/rename/RenameFixtures.java - class spaces for the tests of the renaming
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8Test.java - TestNG test: the decoding, against the bytes the JDK writes
- src/test/java/annotate4j/classfile/utils/ModifiedUtf8EncodeTest.java - TestNG test: the encoding, against the bytes the JDK writes, and the limit of 65 535 bytes
- src/test/java/annotate4j/classfile/utils/DescriptorsTest.java - TestNG test: the forms of a descriptor, the names in their order, the texts that are not read
- src/test/java/annotate4j/classfile/utils/SignaturesTest.java - TestNG test: the three signatures of the grammar, the binary name of a nested class, the binary form of a renamed class type, the texts that are not read
- src/test/java/annotate4j/classfile/tests/corpus/ClassFileTexts.java - a direct walk of a loaded model that reports every descriptor site and every signature site
- src/test/java/annotate4j/classfile/tests/corpus/TextsCorpusTest.java - TestNG test over the corpus: every descriptor and every signature read, and rewritten to itself

---

*Last updated: 2026-12-09*
*Areas: annotate4j.classfile.utils, annotate4j.classfile.rename, annotate4j.classfile.link, annotate4j.classfile.space*
