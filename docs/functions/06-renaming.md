# Renaming Function

## Description

Renames a class — and, with the later stages of the plan, a method, a field or a record
component — consistently over every class file of a set: in the file that declares it
and in every file that names it, in the entry of the constant pool that names the class
and in every descriptor and signature that has the class as its type, in every file of
every multi-release version of a class of a multi-release jar. One request to a `Renamer`
renames a class; one request renames a package with all its classes; a set of requests is
checked as a whole and applied as a whole — everything or nothing.

The mechanism refuses a renaming it can not make consistent and says why: the report
lists every problem with a code, a message and the address of the place in the format of
the [Validator](./03-validator.md). An error blocks the application of the whole set; a
warning does not.

## Key Features

- **One object, one set of requests, one state of the space.** `new Renamer(space,
  options)` holds the requests made to it; `renameClass(oldName, newName)` asks that a
  class is renamed under a new binary name, `renamePackage(oldPackage, newPackage)` that
  every class of a package — and of the packages below it — gets the new package in the
  place of the old one. `check()` reports what the set would do and what is wrong with it
  and changes nothing; `apply()` makes the renaming, all of it or nothing, and returns the
  same report.
- **The classes outside the space.** By default they are read from the platform of the
  running virtual machine; a constructor with an `ExternalDeclarationProvider` gives the
  tests a deterministic provider (see [Reference Linker](../design/04-reference-linker.md)).
- **The names a request may ask for.** A new binary name is identifiers separated by
  `/`, each of at least one code point and without `.`, `;` and `[` (sections 4.2.1 and
  4.2.2 of the specification), and without `<`, `>` and `:`, which a signature can not
  spell; a package is such a name or the empty string, the default package. A name under
  `java/`, a name under `META-INF/versions/` and a name of more than 65 535 bytes in
  modified UTF-8 are refused too. Anything else is `E-NAME-INVALID`, with the reason.
- **A module is never renamed.** The node of a module descriptor is named by its module;
  a request that asks for it is `E-RESERVED-NAME`: the descriptor is not renamed and the
  request is not silently skipped. The classes of the module are renamed like any other
  class.
- **What is found by its name outside the class files.** A class that implements
  `Serializable` or `Externalizable` — itself, through an ancestor of the space or
  through one the provider of external declarations knows — is renamed with
  `W-LOOKED-UP-BY-NAME`: a serialized stream names the class by its name, and a stream
  written before the renaming does not find the class after it.
- **The change of a package.** A request may give a class another package. The mechanism
  compares every relation that depends on run-time packages before and after the renaming
  and refuses the request that breaks one with `E-ACCESS-BROKEN` at the place that loses
  it: a class with default access is no longer accessible from a class that left its
  package, or that it left; a member with default or protected access is no longer
  accessible from a class that moved away, or whose owner moved away — whether the
  reference is a field, a method or a method handle (the constraints of section 5.4.3.5
  on the kind of the handle among them); a protected member reached through its
  declaring class with `getfield`, `putfield` or `invokevirtual` from a subclass that
  moves to another package is refused unless the bytes prove the rule of section 4.10.1.8,
  which they do only when the reference names the subclass itself or a subclass of it; a
  member of a nest does not leave the run-time package of its host; a class with default
  access does not leave the run-time package of the sealed class or interface it extends
  or implements. A move that makes a method with default access override a method it did
  not override, or end an override relation it had, is `E-OVERRIDE-CHANGED` at the method.
  A request that gives every package a new name and merges no two packages — a prefix in
  front of every package — changes none of these relations and is checked only against
  the classes outside the space.
- **The final state is rehearsed before the first change.** Before a model of the space is
  changed, the plan is applied to copies of the files it changes, the copies are linked
  with the other files, and the state of every reference in that final state — in every
  runtime view of a multi-release jar — is compared with the state the renaming expects:
  an untouched reference resolves to the same declaration, a changed one to the renamed
  declaration, a virtual invocation selects the same method for every run-time class. A
  difference is `E-RESOLUTION-CHANGED`, `E-AMBIGUOUS-RESOLUTION` (a set of candidates a
  virtual machine chooses from is not kept whole) or `E-SELECTION-CHANGED` at the place.
  The check reads the bytes the application would write and asks the real linker what
  they mean, so it is independent of every rule the plan computes before it; it changes
  no model of the space.
- **What the space can not see outside it.** A class outside the space that the provider
  of external declarations does not know can declare anything: a class that changes its
  package and names such a class in a package it leaves or enters, extends one, permits
  one as its subclass or shares a nest with one is reported with `W-EXTERNAL-UNKNOWN` at
  the place, naming the class nobody knows. With `strictExternal(true)` these are errors.
- **A package.** `renamePackage(oldPackage, newPackage)` renames every class of the
  package and of the packages below it: `renamePackage("com/x", "p")` makes `p/A` of
  `com/x/A` and `p/sub/B` of `com/x/sub/B`, and the report lists both. A package is
  spelled the way a binary name spells it, with slashes; the empty string is the default
  package, as the old one and as the new one. A package the space holds no class of is
  `E-UNKNOWN-TARGET`. The classes keep their place in the order of the entries, and a
  renamed class gets its canonical path under the new package.
- **String constants that name the class.** A string constant that spells the old name
  of a renamed class — `Class.forName("com.x.Foo")` for one — is data, not a reference
  the class file format knows. By default it is left as it is and reported with
  `W-STRING-OLD-NAME` at the constant: a lookup of the class by that name does not find
  it after the renaming. With `RenameOptions.defaults().adaptClassStrings(true)` the
  `CONSTANT_String_info` entry is pointed at the new name in the form the constant was
  written in — `com/x/Foo` stays binary, `com.x.Foo` stays dotted — and the report lists
  the adaptation as a change of the kind `STRING`. A string that shares its entry with
  the name of the class is adapted through a copy: the entry of the name is not touched.
  Three kinds of string are never adapted: the name an enumeration gives one of its
  constants (`Enum.name()` gives it back), the list of the names of the components of a
  record that its bootstrap method `java/lang/runtime/ObjectMethods.bootstrap` reads, and
  a string value of an annotation, which is reported. When a literal of a record shares
  its entry with that list, the bootstrap arguments are pointed at a copy that keeps the
  old text and the literal is adapted. When the initializer of an enumeration can not be
  decoded, no constant of that file is adapted and every constant that spells an old
  name is reported.
- **What the renaming leaves outside the class files.** The mechanism rewrites class
  files only, and reports every other place that names a renamed class:
  - `W-SERVICE-FILE`: a file of `META-INF/services` names a renamed class in its name
    (the service) or in a line of its content (a provider).
  - `W-MANIFEST-MAIN-CLASS`: `Main-Class` names a renamed class — the jar does not find
    its main class any more. `W-MANIFEST-REFERENCE`: any other attribute of the manifest
    names one (`Premain-Class`, `Agent-Class`, the headers of OSGi among them); the
    manifest is read with `java.util.jar.Manifest`, which joins a header folded over
    lines.
  - `W-RESOURCE-OLD-NAME`: any other resource names a renamed class in its bytes, in the
    binary form, in the dotted form, behind the `L` of a descriptor, or — in a module
    file of Kotlin (`.kotlin_module`), which lists the classes of a package as the
    package and their simple names — as a simple name after the package. A resource that
    names none is not reported, whatever its bytes.
  - `W-MODULE-DESCRIPTOR`: a package directive of a module descriptor — `exports`,
    `opens`, `ModulePackages` — names a package that a renamed class leaves or enters.
    The class references of a descriptor — `uses`, `provides` with its providers,
    `ModuleMainClass` — are rewritten like any other class reference.
  - `W-MR-MANIFEST`: the renaming changes a class file under `META-INF/versions/`, and
    the manifest does not say `Multi-Release: true`.
  - `W-UNPARSABLE-TEXT`: the manifest can not be read; it is scanned like any resource.
  
  Nothing of these is rewritten; the jar writer writes every resource from its bytes.
- **The requests do not cascade.** Every name a request spells is read against the state
  of the space the requests were made against — the version stamp of the first request of
  the set. A request `A → B` is never applied to the result of a request `B → C`: a name
  that is taken in the space stays taken for every request, whether or not its owner is
  renamed too, so a chain or a cycle of names is refused (`E-NAME-TAKEN`).
- **Duplicates, contradictions, refinements.** A request `old == new` is ignored; the same
  request twice is one request; two requests that give one class two names are
  `E-REQUEST-CONFLICT`; a class request refines a package request only when it gives the
  same final name. Two classes that would end under one name are `E-NAME-TAKEN`.
- **The version stamp.** When the space changes by another hand between a request and
  `check()` or `apply()`, the two refuse with an `IllegalStateException`: the requests
  were made against a state that is no more and belong to a new `Renamer`. A successful
  `apply()` consumes the requests; the renamer takes the next ones against the new state.
  An unsuccessful one leaves the requests, the space and its stamp as they were.
- **The plan is built once per stamp.** `check()` builds the plan of the set — every
  change of every class file — once for the version stamp and keeps it; `apply()` at the
  same stamp uses that plan and builds none.
- **All or nothing.** The plan is built and checked before the first byte is changed; the
  application performs what the plan says through the pool editor of every file, and a
  failure on the way takes every change of every file back, in the inverse order of their
  making. The models are not copied and not swapped: the objects of the models keep their
  identity. Only when every file is changed are the entries marked as changed and the
  nodes renamed, so a failed application leaves the stamp of the space and the flag of
  every entry as they were.
- **Where a class is renamed.** In the entry of the constant pool that names the class —
  every `CONSTANT_Class_info`, the one of `this_class`, of a superclass, of an exception
  handler, of a class literal, of a nest or of a permitted subclass among them —, inside
  every descriptor that has the class as its type (the descriptor of an array of it and
  the return descriptor of the class literal of an annotation among them), and inside
  every signature that names it. A descriptor or a signature that names no renamed class
  is left as it was; a class whose name an array entry is named by (`[Lp/D;`) is found by
  the grammar of descriptors, never by a search for a letter.
- **In place or by a copy.** A text that is read as a type and as nothing else is changed
  in place. A text that something else reads too — a string constant that spells the same
  bytes, a member name — and every text of a file that has an attribute the specification
  does not define is left as it is, and the sites that read it as a type are pointed at a
  copy at the end of the pool. The decision is made on the final state of the pool: a
  site wanting a text is pointed at an entry whose final text is that text, so the file
  gains as few entries as it can, whatever the order of the requests.
- **The simple name of a nested class.** Every row of the {@code InnerClasses} attribute
  of every file that names a renamed nested class gives it its new simple name: the last
  segment of the new binary name after `/`, then the suffix after its last `$`. A class
  whose own name did not change — only its package or its outer class did — keeps the
  name the row gave it; the leading number of a local class is dropped the way javac
  dropped it when it wrote the row ({Outer$1Local} is named {Local}); an anonymous
  class keeps the index 0.
- **The suffix form of a signature.** A signature that writes a nested class in the suffix
  form {Lpkg/Outer<TT;>.Inner;} names the outer class too. When the whole class
  {pkg/Outer$Inner} is renamed, the class type is printed in the binary form of its new
  name; when only {pkg/Outer} is renamed, the inner class keeps its name and the class
  type is printed in the binary form of that name, {Lpkg/Outer$Inner;}, so that the text
  no longer names a class that is not called so.
- **What the mechanism can not see is reported.** When the set changes a file that has an
  attribute the specification does not define, every such attribute is reported with
  {@code W-OPAQUE-ATTRIBUTE}: its bytes may name classes the mechanism can not rewrite,
  and nothing of the file is changed in place. When the set changes a file in which a
  descriptor or a signature of a type site is a text the grammar does not read, the text
  is {@code E-UNPARSABLE-TEXT} at its site: whether it names a renamed class can not be
  told. A file the set does not change is left alone with its unreadable texts.
- **The limits are checked before anything changes.** A pool that can not hold the entries
  the set would add is `E-POOL-OVERFLOW`; a descriptor, a signature or a name that needs
  more than 65 535 bytes once the classes are renamed into it is `E-UTF8-TOO-LONG` at
  the site. Both are problems of the report, never exceptions on the way.
- **The paths of the output are checked before anything changes.** A class whose new
  canonical path would be the path of an entry that keeps it is `E-NAME-TAKEN` with the
  address of both; a class whose new name would give its file a path under
  `META-INF/versions/` — a path that reads back as a file of another multi-release
  version — is `E-NAME-INVALID`.
- **The node under its new name.** After `apply()` the class is found under its new
  binary name and under no other: `ClassSpace.node(oldName)` is `null` and
  `ClassSpace.node(newName)` gives the node with the same files and the same models, at
  the same place among the nodes. The jar writer gives a renamed class its canonical path
  ([Class Space and Jar Writing](./04-class-space-and-jar-writing.md)).
- **The report.** `RenameReport.problems()` gives every `RenameProblem` — a code, a
  severity `ERROR` or `WARNING`, a message and a location; `hasErrors()`, `hasWarnings()`
  and `problems(code)` ask for parts of it. `RenameReport.renames()` gives every
  `RenameChange` — a kind, the key before and the key after — including the renamings no
  request named, in a fixed order: the classes in the order of the nodes of the space.
- **The options.** `RenameOptions.defaults()`, `adaptClassStrings(boolean)` and
  `strictExternal(boolean)`; an options object is immutable, a method with the name of an
  option gives a copy with the option set. `adaptClassStrings(true)` adapts the string
  constants that spell an old name (above); `strictExternal(true)` makes
  `W-EXTERNAL-UNKNOWN` an error.

## The codes of the report

| code | level | what it says |
|---|---|---|
| `E-UNKNOWN-TARGET` | error | a class, a member or a package the space does not hold is asked for; a method a request for one file addresses is not static and not private in that file |
| `E-REQUEST-CONFLICT` | error | two requests disagree on the new name of one class or member |
| `E-NAME-TAKEN` | error | a new name is the name of a class of the space, or the new name of another request; the new name with the descriptor of a member the same class declares; two members that would end under one name and descriptor; or the canonical path of the new name is the path of an entry that keeps it |
| `E-NAME-INVALID` | error | the new name is not a name a class file can spell, is under `java/` or `META-INF/versions/`, or would give the file a path under `META-INF/versions/` |
| `E-RESERVED-NAME` | error | a module descriptor is asked for as a target; a constructor, a class initializer, the `values()` and the `valueOf(String)` of an enumeration, a field with `ACC_ENUM`, or the backing field or the accessor of a record component, which `renameRecordComponent` renames |
| `E-NAME-TAKEN-IN-HIERARCHY` | error | a method is renamed to the name and descriptor that an ancestor or a descendant of its class declares: the renaming would make an override there was not |
| `E-EXTERNAL-OVERRIDE` | error | the family overrides, or a virtual invocation of the space selects as, a method of a class outside the space — the first version refuses every method of the name that an ancestor outside the space declares |
| `E-RECORD-COMPONENT-FAMILY` | error | the accessor of a record component is tied by the override or the selection to other members of the space: the coordinated renaming is not of the first version |
| `E-BOOTSTRAP-UNSUPPORTED` | error | a bootstrap method of the class library whose structure the mechanism does not read, at a call site the renaming touches |
| `E-ACCESS-BROKEN` | error | an access that held before the renaming does not hold after it: a class, a member, a method handle, a nest or a sealed class of another run-time package |
| `E-OVERRIDE-CHANGED` | error | a move makes or ends an override relation of methods with default access |
| `W-EXTERNAL-UNKNOWN` | warning | the renaming depends on a class outside the space that the provider does not know: a class that changes its package, or a family whose ancestor chain the provider can not read |
| `W-SAME-NAME-LEFT` | warning | methods of the name that the family is renamed from, of another descriptor, stay as they are |
| `W-SHADOWED-FIELD` | warning | a field is renamed to the name that an ancestor or a descendant of its class declares, and the rehearsal proved that no reference changes its target |
| `E-RESOLUTION-CHANGED` | error | a reference resolves to another declaration after the renaming than the renaming expects |
| `E-AMBIGUOUS-RESOLUTION` | error | a set of candidates a virtual machine chooses from is not kept whole |
| `E-SELECTION-CHANGED` | error | a virtual invocation selects another method on a run-time class of the space |
| `W-STRING-OLD-NAME` | warning | a string constant, or a string value of an annotation, spells the old name of a renamed class and is left as it is |
| `W-SERVICE-FILE` | warning | a file of `META-INF/services` names a renamed class in its name or its content |
| `W-MANIFEST-MAIN-CLASS` | warning | `Main-Class` of the manifest names a renamed class |
| `W-MANIFEST-REFERENCE` | warning | another attribute of the manifest names a renamed class |
| `W-RESOURCE-OLD-NAME` | warning | a resource names a renamed class in its bytes |
| `W-MODULE-DESCRIPTOR` | warning | a package directive of a module descriptor names a package a renamed class leaves or enters |
| `W-MR-MANIFEST` | warning | a changed versioned class file behind a manifest without `Multi-Release: true` |
| `W-UNPARSABLE-TEXT` | warning | the manifest can not be read |
| `W-LOOKED-UP-BY-NAME` | warning | what is found by its name outside the class files: a renamed class that implements `Serializable` or `Externalizable` or declares a native method; the `main` of an application, a native method, the methods of serialization and the implementation method of a lambda; a field of a class that implements `Serializable`, whose name a serialized stream stores |
| `W-OPAQUE-ATTRIBUTE` | warning | an attribute the specification does not define of a file the set changes may name classes the mechanism can not rewrite |
| `E-MR-DIVERGES` | error | the versions of a multi-release class declare a member differently |
| `E-UNPARSABLE-CODE` | error | a method whose `code[]` can not be decoded, in a file the renaming would change |

The codes the later tasks of the plan add are documented here as they come.

## Renaming members

`renameMethod(owner, name, descriptor, newName)` and
`renameField(owner, name, descriptor, newName)` rename a member of the space. A field,
a static and a private method are renamed as one declaration — a member of a
multi-release class with the same flags and the same supertypes in every file of it is
one logical member, and the request renames it in every file; a member the files declare
differently is `E-MR-DIVERGES`, and the requests with a
[`ClassFileEntry`](../design/03-class-space-and-jar-writer.md) instead of the owner name
each name one file of it. A non-private instance method is renamed with its **family**:
the methods that override it or that it overrides (section 5.4.5), the methods the virtual
invocations of the space select for it (section 5.4.6), and the members of the candidate
sets it belongs to — all with one name, for the relations of the specification are
relations of one name.

```java
Renamer renamer = new Renamer(space, RenameOptions.defaults());
renamer.renameMethod("com/x/Foo", "calculate", "(I)J", "measure");
renamer.renameMethod(classFileEntry, "secret", "(I)J", "measure2");   // one file of a multi-release class
renamer.renameField("com/x/Foo", "name", "Ljava/lang/String;", "title");
renamer.renameRecordComponent("com/x/Point", "x", "I", "a");
```

- **The names a member may take.** A simple name: without `.`, `;`, `[`, `/`, not
  `<init>` and not `<clinit>`, at most 65 535 bytes. The name with the descriptor of
  a member the same class declares is `E-NAME-TAKEN`; for a method, the name with the
  descriptor that an ancestor or a descendant of its class declares is
  `E-NAME-TAKEN-IN-HIERARCHY` — the renaming makes no override there was not. For
  a field the name that an ancestor or a descendant declares is shadowing: the plan models
  the resolution of every reference through the final names and refuses the one the
  renaming retargets with `E-RESOLUTION-CHANGED`; a shadowing it proves safe is
  `W-SHADOWED-FIELD`.
- **What the family brings.** A family that overrides, or that a virtual invocation of
  the space selects as, a method of a class outside the space is
  `E-EXTERNAL-OVERRIDE` — the first version refuses every family of the name that
  a known ancestor outside the space declares, the method of the bridge that delegates to
  it among them. An ancestor nobody knows is `W-EXTERNAL-UNKNOWN`, an error with
  `strictExternal(true)`. The methods of the name of another descriptor in the classes of
  the family stay as they are: `W-SAME-NAME-LEFT`. A candidate set the renaming can not
  keep whole is `E-AMBIGUOUS-RESOLUTION`.
- **Where the name is written.** The declaration of the member, the
  `CONSTANT_NameAndType_info` entry of every reference that resolves to it — changed in
  place when it is the only consumer, copied when another reference or a call site reads
  it —, the `EnclosingMethod` attribute that names it, the element of an annotation of
  that type, and the call site of the `LambdaMetafactory` whose SAM it is. The SAM is
  matched by the pair of the name the call site spells and the method type of the first
  argument of the bootstrap; the other names of the bootstraps stay as they are, and
  a bootstrap of the metafactory that the mechanism can not read, at a call site that
  names a renamed member, is `E-BOOTSTRAP-UNSUPPORTED`.
- **What is found by its name.** `main`, a native method, the methods of serialization
  (`writeObject`, `readObject`, `writeReplace`, `readResolve`), the implementation method
  of a lambda and a field of a `Serializable` class are renamed with
  `W-LOOKED-UP-BY-NAME`: the launcher, the loader, the stream and the serialized lambda
  spell their names, and the mechanism rewrites the class files alone.

## Renaming record components

`renameRecordComponent(owner, name, descriptor, newName)` renames a component of a record
as a whole: the backing field, the accessor, the row of the `Record` attribute, the
parameter of the canonical constructor, the method handles of the `ObjectMethods`
bootstrap and the list of the names it reads — pointed at a copy with the new names,
while a string an `ldc` loads stays. The name of another component, whatever descriptor,
is `E-NAME-TAKEN`; the backing field and the accessor are refused as their own requests
with `E-RESERVED-NAME`; the accessor that is tied to other members of the space is
`E-RECORD-COMPONENT-FAMILY`, and the accessor that implements a method outside the space
is `E-EXTERNAL-OVERRIDE`.

## The constants of an enumeration

A field with `ACC_ENUM` is not renamed: the name of a constant is what `Enum.name()`
returns and what the initializer of the enumeration spells as a string, and the renaming
of the field alone would make the two disagree. The class of an enumeration is renamed
like any other class: the type of the constants follows it, `Enum.name()` and
`Enum.valueOf()` keep working, and the string of the creation is never adapted.

## Limitations

A renaming keeps the class files of the space consistent and reports what it can not
keep. What is reported is not repaired, and some of what breaks is outside the reach of
the class file format, where nothing says that it is there:

- **Nothing outside the class files is rewritten.** The string constants that spell an old
  name — unless `adaptClassStrings(true)` adapts them —, the service files, the manifest,
  the resources and the package directives of a module descriptor stay as they are and are
  reported with the codes above. Code outside the space that names a renamed class by a
  literal, in a script, in a configuration file or in a native library, is not seen at
  all: the space knows the classes it holds.
- **A name computed at run time.** `adaptClassStrings(true)` follows a string constant
  that is the old name and nothing else: a name built from parts, read from a file or
  received over a wire is found by no oracle. `Class.getName()` gives the new name, and
  so does `toString()` of the class; a comparison with the old name spelled out in a
  constant is what the adaptation of the constant repairs.
- **A native method.** The virtual machine binds a native method to the function of a
  library whose name is derived from the binary name of the class and the name of the
  method (`Java_p_Foo_bar` for `p/Foo.bar`). A renamed class that declares a native
  method does not find its function any more unless the library is renamed with it. No
  attribute of the class file says which function it binds: the renaming of the class
  warns with `W-LOOKED-UP-BY-NAME`, and so does the renaming of the method itself.
- **Serialization and reflection by name.** A serialized stream names its classes, and the
  fields of its serializable classes, by their names: a class that implements
  `Serializable` or `Externalizable` is renamed with `W-LOOKED-UP-BY-NAME`, and so is
  every field of it, and a stream written before the renaming does not load after it. A
  lookup of a class, of a method or of a field by its name — `Class.forName`,
  `ClassLoader.loadClass`, `Class.getDeclaredField`, a file of `META-INF/services` — finds
  a renamed member only under its new name; a name spelled in a string constant that the
  mechanism can not tell from any other string is left as it is.
- **What the space can not see.** A class outside the space that the provider of external
  declarations does not know is `W-EXTERNAL-UNKNOWN` wherever the renaming makes a
  decision that depends on it; `strictExternal(true)` makes these errors. An attribute
  the specification does not define is `W-OPAQUE-ATTRIBUTE` and nothing of its file is
  changed in place; a text of a descriptor or a signature that the grammar does not read
  is `E-UNPARSABLE-TEXT`, a method whose `code[]` can not be decoded is
  `E-UNPARSABLE-CODE`.
- **The limits of the format.** A constant pool holds at most 65 534 entries and a text at
  most 65 535 bytes; a renaming that needs more is `E-POOL-OVERFLOW` or `E-UTF8-TOO-LONG`
  before anything changes, and the tool leaves such a class as it is
  ([Rename Sweep](./05-rename-sweep.md)).
- **A multi-release jar.** Every version of a class is renamed together; the versions must
  declare the same members (`E-MR-DIVERGES`), and the class files of a version are
  verified for their own version and loaded for the runtime that selects them.
- **What the oracles see.** The oracles of a renaming
  ([Test Corpus](../design/02-test-corpus.md)) read the jar written and load every class
  of it; a reference left in a method body is seen when the code that makes it runs. They
  prove the jar, not the program: what the program does with a name it computes is
  outside them.

## What is deferred to a later version

The plan keeps what the first version does not guarantee in one list; everything on it is
refused or reported by the codes above, never silently skipped:

- the coordinated renaming of the component of a record whose accessor belongs to an
  override or selection family (`E-RECORD-COMPONENT-FAMILY` above) — the accessor with
  a family of its own is refused;
- the renaming of every method of one name of a class, whatever descriptor — a family is
  renamed by one descriptor, and the methods of the same name of another descriptor stay
  (`W-SAME-NAME-LEFT` above);
- the renaming of a constant of an enumeration together with the name `Enum.name()`
  returns and the string its creation spells (`E-RESERVED-NAME` above);
- the rewriting of the package directives of a module descriptor — `exports`, `opens`,
  `ModulePackages` (`W-MODULE-DESCRIPTOR` above);
- explicit library jars and the image of the running JDK as sources of the external
  declarations — the first version reads the platform of the running virtual machine
  (`W-EXTERNAL-UNKNOWN` above);
- the parallel loading of a class space, and custom handlers of the attributes the
  specification does not define — the first version loads one space in one thread and
  treats an unknown attribute as opaque bytes (`W-OPAQUE-ATTRIBUTE` above);
- the execution of the renamed jar from a module path — the guarantees are made for the
  class path, and the package directives give warnings;
- the compaction and the renumbering of a constant pool — the mechanism adds entries at
  the end of a pool and moves no index.

## Related Documentation

### Technical Details
- [Renaming](../design/06-renaming.md) - the `Renamer`, the requests, the edit plan, the application that is all or nothing
- [Reference Linker](../design/04-reference-linker.md) - where every name is written and what every reference means
- [Pool Editor](../design/05-pool-editor.md) - the one place a constant pool is changed, with its undo log
- [Class Space and Jar Writer](../design/03-class-space-and-jar-writer.md) - the nodes and entries the renaming changes and the paths of the output

### Source Files
- src/main/java/annotate4j/classfile/rename/Renamer.java - the mechanism: the requests, `check()`, `apply()`, `families()`, `expectedState()`
- src/main/java/annotate4j/classfile/rename/Members.java - the resolution of the member requests and the checks of the plan
- src/main/java/annotate4j/classfile/rename/MemberRenames.java - the final names of the members and of the references
- src/main/java/annotate4j/classfile/rename/Families.java - the closure of the override and of the selection
- src/main/java/annotate4j/classfile/rename/Lambdas.java - the bootstrap methods of the lambdas and of the records
- src/main/java/annotate4j/classfile/rename/RenameOptions.java - the options
- src/main/java/annotate4j/classfile/rename/RenameReport.java - the report of a set of requests
- src/main/java/annotate4j/classfile/rename/RenameChange.java - one renaming the set makes
- src/main/java/annotate4j/classfile/rename/RenameProblem.java - one problem of the renaming
- src/main/java/annotate4j/classfile/rename/Request.java - a request: a class or a package
- src/main/java/annotate4j/classfile/rename/Requests.java - the resolution of the requests into the final names
- src/main/java/annotate4j/classfile/rename/BinaryNames.java - what a new name must be to be written into a class file
- src/main/java/annotate4j/classfile/rename/LookedUpByName.java - whether a class implements `Serializable` or `Externalizable`
- src/main/java/annotate4j/classfile/rename/ClassRenames.java - the final names of the classes
- src/main/java/annotate4j/classfile/rename/Hierarchy.java - the classes of one runtime view under one naming of them: before, or after
- src/main/java/annotate4j/classfile/rename/PackageChange.java - the checks of a change of package: access, protected members, method handles, nests, sealed classes, overriding
- src/main/java/annotate4j/classfile/rename/Rehearsal.java - the final state rehearsed on copies of the changed files and linked, before the first model changes
- src/main/java/annotate4j/classfile/rename/StringConstants.java - the string constants that spell an old name: adapted in their form, or reported
- src/main/java/annotate4j/classfile/rename/ResourceWarnings.java - the service files, the manifest, the resources, the module descriptors and the multi-release manifest that are left as they are and reported
- src/main/java/annotate4j/classfile/space/MultiReleaseManifest.java - whether the manifest of the entries makes the jar multi-release
- src/main/java/annotate4j/classfile/rename/RenameOracles.java - the oracles of a renaming over the written jar: the validator, the stale types, the references inside the jar, the bytes, the virtual machine, the state of the references
- src/main/java/annotate4j/classfile/link/OverrideRules.java - the one rule of section 5.4.5, asked of the resolver and of both worlds of a renaming
- src/main/java/annotate4j/classfile/link/OverrideContext.java - what the rule of overriding needs to know about the classes
- src/main/java/annotate4j/classfile/rename/EditPlan.java - the plan of a set of requests
- src/main/java/annotate4j/classfile/rename/FilePlan.java - the change of one class file
- src/main/java/annotate4j/classfile/rename/Texts.java - what a site that reads a text as a type is to say: class names, descriptors, signatures
- src/main/java/annotate4j/classfile/rename/InnerNames.java - the simple name a row of the `InnerClasses` attribute gives a renamed nested, local or anonymous class
- src/main/java/annotate4j/classfile/rename/VirtualPool.java - the constant pool of a file as the plan leaves it
- src/test/java/annotate4j/classfile/rename/RenamerTest.java - TestNG test: the frame of the mechanism and its requests
- src/test/java/annotate4j/classfile/rename/EditPlanTest.java - TestNG test: the texts, in place or by a copy, the limit of a pool and of a text, the paths of the output, the undo log
- src/test/java/annotate4j/classfile/rename/ClassRenameTest.java - TestNG test: the `InnerClasses` attribute, arrays and class literals of annotations, a shared string constant, the suffix form of a signature, an untouched file, an opaque attribute, an unreadable text
- src/test/java/annotate4j/classfile/rename/ClassNameRulesTest.java - TestNG test: the names a request may ask for, a module as a target, a serializable class
- src/test/java/annotate4j/classfile/rename/PackageChangeTest.java - TestNG test: the change of a package — access, protected members, method handles, nests, override relations, sealed classes, the unknown outside
- src/test/java/annotate4j/classfile/rename/RehearsalTest.java - TestNG test: the final state is what the renaming expects, a change the plan does not make turns the oracle red, a difference is named by its kind
- src/test/java/annotate4j/classfile/rename/PackageRenameTest.java - TestNG test: a package with the packages below it, a package below on its own, the default package, a dotted name
- src/test/java/annotate4j/classfile/rename/WarningsTest.java - TestNG test: string constants adapted or reported, enumerations and records, service files, the manifest, resources, a module descriptor, a multi-release layout without its attribute
- src/test/java/annotate4j/classfile/tests/corpus/ResourceWarningsCorpusTest.java - TestNG test over the corpus: the resources of jackson-core and kotlin-stdlib are reported and not rewritten
- src/test/java/annotate4j/classfile/space/ClassSpaceVersionedModelTest.java - TestNG test: a class file of a multi-release version added by hand
- src/test/java/annotate4j/classfile/tests/corpus/PackageChangeCorpusTest.java - TestNG test over the corpus: one class of commons-lang3 does not move away, the whole package does
- src/test/java/annotate4j/classfile/rename/RenameFixtures.java - class spaces for the tests of the renaming
- src/test/java/annotate4j/classfile/rename/RenameOraclesTest.java - TestNG test: the oracles over the written jar
- src/test/java/annotate4j/classfile/rename/MultiReleaseRenameTest.java - TestNG test: every runtime of a multi-release jar reads the same version of every class before and after the renaming
- src/test/java/annotate4j/classfile/tests/rename/RenameProgramTest.java - TestNG test: the program of the renaming, compiled for the releases 8, 11, 17 and 21, says the same after every class is renamed
- src/test/resources/rename/base/rename/App.java - the sources of the program of the renaming
- src/test/resources/rename/records/rename/records/Records.java - the records of the program of the renaming, compiled from release 17
- src/test/java/annotate4j/classfile/tests/corpus/ClassRenameCorpusTest.java - TestNG test over the corpus: every class of three artifacts is renamed and every oracle is green
- src/main/java/annotate4j/classfile/handler/RenameSweep.java - the tool: `RenameSweep classes` renames every class of every jar and asks the oracles of the jar written

### Related Functions
- [Class Space and Jar Writing](./04-class-space-and-jar-writing.md) - the space the renaming changes and the jar it is written to
- [Validator](./03-validator.md) - the format of the addresses of the report

## Implementation Notes

```java
Renamer renamer = new Renamer(space, RenameOptions.defaults());
renamer.renameClass("com/x/Foo", "a");                           // binary names (§4.2.1)
renamer.renamePackage("com/x", "p");

RenameReport report = renamer.check();                           // nothing changes
if (!report.hasErrors()) {
    report = renamer.apply();                                    // all or nothing
}
for (RenameProblem problem : report.problems()) {                // code, ERROR or WARNING, message, address
    System.out.println(problem);
}
for (RenameChange change : report.renames()) {                   // what the set renamed
    System.out.println(change.kind() + " " + change.oldKey() + " -> " + change.newKey());
}
JarWriteReport writeReport = space.write(Path.of("out.jar"));
```

The example below copies its own class file into a directory, loads the directory as a
space, renames the class, writes the space to a jar and loads the renamed class from
that jar. It is compiled and executed by `DocumentationTest`
(`src/test/java/annotate4j/classfile/tests/docs/DocumentationTest.java`), so it always
matches the current public API:

```java
import annotate4j.classfile.rename.RenameOptions;
import annotate4j.classfile.rename.RenameReport;
import annotate4j.classfile.rename.Renamer;
import annotate4j.classfile.space.ClassSpace;

import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;

public class RenameExample {

    public static String describe() {
        return "renamed";
    }

    public static void main(String[] args) throws Exception {
        // a directory with one class file: the class file of this example
        Path work = Files.createTempDirectory("rename-example");
        Path classes = Files.createDirectories(work.resolve("classes"));
        try (InputStream in = RenameExample.class.getResourceAsStream("RenameExample.class")) {
            Files.write(classes.resolve("RenameExample.class"), in.readAllBytes());
        }

        ClassSpace space = ClassSpace.load(classes);
        Renamer renamer = new Renamer(space, RenameOptions.defaults());
        renamer.renameClass("RenameExample", "Renamed");
        RenameReport report = renamer.check();
        if (report.hasErrors()) {
            throw new AssertionError("the renaming is refused: " + report.problems());
        }
        report = renamer.apply();
        Path jar = work.resolve("out.jar");
        space.write(jar);

        // the renamed class is loaded from the jar, and from nowhere else
        URL[] urls = {jar.toUri().toURL()};
        try (URLClassLoader loader = new URLClassLoader(urls, ClassLoader.getPlatformClassLoader())) {
            Class<?> renamed = Class.forName("Renamed", true, loader);
            String described = (String) renamed.getMethod("describe").invoke(null);
            System.out.println(renamed.getName() + " is " + described + "; " + report.renames().get(0).oldKey()
                    + " is now " + report.renames().get(0).newKey());
        }
    }
}
```

---
*Last updated: 2026-12-09*
*Areas: annotate4j.classfile.rename*
