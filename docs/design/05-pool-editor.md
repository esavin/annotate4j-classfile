# Pool Editor Design

## Overview

The renaming mechanism of the plan (`classfile-rename-plan.md`, a sibling of the
repository) renames a class, a method or a field in every file of a set at once. A name is
spelled in the constant pool — in the entry that names the class, inside the descriptors
and the signatures, in the `NameAndType` entry of a member — and it is referenced through
the indexes the fields of the model and the operands of the instructions hold. The pool
editor is the layer that changes the pool: it is built in the package
`annotate4j.classfile.pool` by the plan's stage 4 (plan task 4.1, section 4.5 of the plan)
and is the one place where an entry of a pool is changed or added and where an index of
the model is pointed at another entry. The [Reference Linker](./04-reference-linker.md)
tells it what every entry is read as; the edit plan and the `Renamer` of the plan's
stages 5 and 6 ask it for every change.

Nothing the editor does moves an index. An existing entry is changed in place or bypassed
by a copy at the end of the pool, so not one byte of a `code[]` array is rewritten and not
one `attribute_length` changes: an `ldc` with its one-byte operand and the offsets of the
branches of a method are never touched.

## Architecture / Components

### PoolEditor — the one place a pool changes
**File:** src/main/java/annotate4j/classfile/pool/PoolEditor.java
**Purpose:** the editor of the constant pool of one class file. One instance belongs to one
`ClassFile` and is created with what the linker found in that file — the `FileSites`, the
sites and the roles of every `Utf8` entry of its pool.
**Features:**
- `utf8(text)` — the index of the `CONSTANT_Utf8_info` entry whose bytes are the modified
  UTF-8 of the text: the entry the pool holds, or a new one at the end of the pool.
- `nameAndType(name, descriptor)` — the `CONSTANT_NameAndType_info` entry of a pair the
  pool holds, or a new one; the name and the descriptor are the final ones, and the texts
  the pool lacks are added before the pair, so that a pair never keeps a descriptor of its
  own.
- `copyNameAndType(index, name, descriptor)` and `copyString(index, text)` — a copy of an
  entry at the end of the pool with the final texts. The original stays where it is for
  whatever goes on reading it: a reference that is to name the member as before, an `ldc`
  whose operand is a byte of `code[]`.
- `setClassName(classIndex, name)` — points a `CONSTANT_Class_info` entry at the `Utf8`
  entry of a binary name; the entry the class spelled before is left as it is.
- `setText(utf8Index, text)` — changes a `Utf8` entry in place: its bytes, its length and
  its decoded text. Only an entry that is read as a type and as nothing else, in a file
  without an attribute the specification does not define, is changed in place;
  `canChangeInPlace(utf8Index)` is the same question without the refusal.
- `redirect(site, newIndex)` — points a site, a field of the model that holds an index, at
  another entry. The operand of an instruction is refused: it is a byte of `code[]`.
- `constantPoolCount()`, `positions()`, `room()` and `requireRoom(additions)` — the counter
  of the pool as the unsigned `u2` it is, how many entries the pool holds, how many it can
  still take, and the check a caller makes before it plans a set of additions.
- `isChanged()` — whether an operation of the editor changed the model; the renaming
  mechanism marks the class file as changed with the space only when the flag is set.
- `undo()` — takes every change of the editor back.

**API / Interface:**
```java
public PoolEditor(ClassFile file, FileSites sites)
public int utf8(String text)
public int nameAndType(String name, String descriptor)
public int copyNameAndType(int index, String name, String descriptor)
public int copyString(int stringInfoIndex, String text)
public void setClassName(int classIndex, String name)
public void setText(int utf8Index, String text)
public int constantPoolCount()
public void redirect(ReferenceSite site, int newIndex)
public boolean isChanged()
public boolean canChangeInPlace(int utf8Index)
public int positions()
public int room()
public void requireRoom(int additions)
public void undo()
```

### The invariants after every operation
The invariants of section 4.5 of the plan, held after every operation of the editor and
checked by `src/test/java/annotate4j/classfile/pool/PoolEditorTest.java`,
`PoolEditorLimitTest.java` and `PoolEditorUndoTest.java`:
- **The index of an existing entry does not change.**
- **A new entry goes to the end of the list the pool already is.** The list is never
  replaced: the entries of the pool, the instructions and the context of the validator hold
  it. A `Utf8`, a `NameAndType` and a `String` entry take one position each, so no
  placeholder is needed.
- **`constant_pool_count` is one more than the size of the list.** The model keeps the
  counter in a signed `short`; the editor writes it after every entry added and every entry
  taken back, and the dumper of the project refuses a file whose counter and list disagree.
- **A new entry has its tag, a `Utf8` entry its `length` in bytes and its bytes, and every
  new entry knows the pool** through `setConstantPoolList` with the very list of the class
  file.
- **A text is found by its bytes, never by its decoded text alone.** The decoded text of a
  malformed entry may equal a well-formed text while its bytes are not the encoding of it
  (a truncated sequence decodes to `U+FFFD`); such an entry is not taken for the text, and
  a new canonical entry is added instead.
- **A text the entry already decodes to changes nothing.** `setText` with the text the
  entry holds, and `setClassName` with the name the entry spells, are real no-ops: nothing
  is looked up, nothing is re-encoded — not even a malformed entry — and `isChanged()`
  keeps its answer.
- **Not one byte of `code[]` and not one `attribute_length` changes.** The editor writes
  texts, entries, indexes of the model fields and the counter, and nothing else.
- **65 534 positions is the limit.** `constant_pool_count` is a `u2`, and the index 0 is no
  entry. A chain of a text and the entry that needs it is checked whole before its first
  link is added: a pool with one position left refuses a pair that needs a new text and
  adds nothing, and a full pool refuses everything. The renaming mechanism checks the whole
  set of its additions before it changes anything (`requireRoom`); every operation of the
  editor checks again for itself, as a defensive invariant.

### The roles of an entry, as the editor sees them now
The linker gives the editor the roles of every `Utf8` entry of the file as its walk saw
them: how many sites of every kind point at the entry. The editor keeps the count itself
and follows every change, because the walk of the linker is a snapshot and the editor
changes the file after it:
- a site that is pointed at another entry gives its role to that entry and takes it from
  the one it left (`redirect`, `setClassName`);
- a text nothing reads can not be changed in place — there is no type site to rewrite —
  and becomes a class name that may be changed once the name of a class is pointed at it;
- a string constant that comes to share an entry with a class name makes the entry one
  that may not be changed in place: the string would change with the name.

A change in place is allowed exactly when `FileSites.editableInPlace` allows it in the
linker and the count of the editor agrees: type roles and at least one of them, and no
attribute the specification does not define — the bytes of such an attribute may read the
entry too, so in a file that has one the entry is copied and the type sites are pointed at
the copy.

### The indexes of the editor
The editor finds an entry through an index and never by walking the pool: an index of the
`Utf8` entries by their decoded text and an index of the `NameAndType` entries by their
name and their descriptor, built once over the pool when the editor is created and after
every undo. The candidates an index names are told apart by their bytes. The indexes
follow every change: a text changed in place moves its entry under the text it decodes to
now, and every `NameAndType` entry that holds its index moves under the pair it names now;
a pair whose name or descriptor is pointed elsewhere moves the same way. The corpus test
compares every answer of `utf8` and `nameAndType` after a real change with a walk of the
pool that knows nothing of the indexes.

### The undo log — decision D18 of the plan
Every change records the way back before it is made:
- an entry about to be added records how to remove it from the end of the list and to give
  the counter back;
- an index about to be written records the index the site held;
- a text about to be changed records the very array of bytes and the length the entry had.

`undo()` plays the log from its end, so that a place redirected twice ends where it began,
and builds the indexes and the roles over the model again. The model is what it was when
the editor was created, object by object — the same list, the same entries, the same arrays
of bytes, the same indexes, the same counter — and the class file is written as it was.
The models are not copied and not swapped: the objects of the model keep their identity
through an edit, an undo and an edit again — and the instructions and the context of the
validator hold the list of the pool. The guarantee does not extend to a broken virtual
machine or to `OutOfMemoryError`.

**A sequence of edits is all or nothing for the editor itself.** Every public operation
runs under one guard: when it fails for any reason — a refused text, an index that is no
entry, a site that is stale, a list that does not accept a change — everything the editor
did before it is taken back and the failure is thrown on, with a failure of the rollback
attached as suppressed. A write that fails drops the step it recorded, since nothing was
written. The editor is then as a fresh one and may be used again. This is the foundation
of the atomic `apply()` of the plan's stage 5: when the editor of one file fails, it has
already restored its own file, and the `Renamer` undoes the editors of the other files.

### FullPool — a class file whose pool is full
**File:** src/test/java/annotate4j/classfile/pool/FullPool.java
**Purpose:** the fixture of the tests of the limits. The class file is built by the test,
byte by byte, and is never run. Its pool holds
65 534 entries — the most a `u2` counter can say — with the positions the tests need: two
`String` entries at 128 and 255 that the `code[]` of a constructor loads with `ldc`, whose
operand is a `u1`; a `Utf8` entry and a `Class` entry at 32 768 and 32 769, the first
indexes that are negative as a signed `short`; and the same at 65 533 and 65 534, the last
positions a pool holds.
**Features:**
- The class file is read with the loader of the project, which takes a few seconds for a
  pool of this size.
- The class implements the `Class` entry of the high position twice, so that a list of
  indexes can be pointed at another entry.

## Design Decisions

- **The roles are passed to the editor, and the editor keeps them current.** The editor
  does not walk the model: the linker did, and its `FileSites` is what the plan asks to
  hand over ("the editor is passed the roles of the entries of the file"). But the walk is
  a snapshot, and a role decided from it alone would be wrong after the first redirect — an
  entry nothing read becomes a class name, an entry a string comes to share stops being a
  type alone. The editor counts the sites itself from the walk and moves a role with every
  site it points elsewhere.
- **A change in place needs `FileSites.editableInPlace`, opaque attributes included.** The
  plan says the editor "prefers copy-and-repoint to in-place change" in a file with an
  attribute the specification does not define. The stage read this as the rule the linker
  already states: such a file never changes an entry in place, because nothing can tell
  which entry the bytes of the attribute read. The test of the linker's opaque attribute
  (`RolesTest`) is reused to prove the refusal.
- **A text is found by its bytes and a no-op by its decoded text.** These are two different
  questions and they have two different answers. Finding an entry for a text must compare
  bytes: the lossy decoding of a malformed entry can equal a well-formed text. Deciding
  whether a change changes nothing must compare decoded texts: the renaming mechanism
  computes a new text from the name an entry decodes to, and a malformed entry that is
  given back its own decoded text must not be re-encoded — the promise is that a file the
  renaming does not touch is written from what it held. The two rules together keep a
  malformed entry out of every lookup and in every no-op.
- **A site is redirected once, from the walk of the linker.** `redirect` requires the site
  to hold what it held when the linker walked the file. A site another editor, or an
  earlier operation, already pointed elsewhere is refused as stale rather than trusted: the
  sites of a walk say what it saw, and the linker is built for one state of the space. The
  edit plan of the plan's stage 5 redirects every site once, from one walk; a test that
  points the same place elsewhere again builds a `ReferenceSite` that says what the place
  holds now.
- **The entry at the new index must be what the kind of the site says.** `redirect` refuses
  a `CONSTANT_Class_info` site pointed at a `Utf8` entry, an index where no entry stands —
  0, past the end, the second position of a long or a double constant — and the operand of
  an instruction. The editor is the one place an index is written, and a file written with
  an index of the wrong kind is a file a virtual machine rejects.
- **A copy is always a new entry; a text is always shared.** `copyNameAndType` and
  `copyString` add an entry even when the pool holds one with the same texts, because their
  purpose is that the original stays for its other readers; the texts of a copy are
  interned like every text. The set of additions of the plan's stage 5 is therefore exact:
  a copy is one entry, plus one for each text the pool lacks.
- **An operation that fails takes everything the editor did back.** See the undo log above.
  The alternative — a failed operation leaves the earlier ones standing and the caller
  undoes — puts the burden of the all-or-nothing promise of the plan on every caller; the
  editor itself keeps it. One consequence is deliberately documented: a caller can not
  provoke a refusal in the middle of a sequence to ask a question, so `canChangeInPlace`
  is the question `setText` refuses, and the tests ask it where they used to provoke.
- **The indexes are rebuilt, not replayed, by undo.** The reverse of the re-keying of every
  pair a changed text holds is as much code as the re-keying itself and easier to get
  subtly wrong; the pool is walked once more instead, with the code that built the indexes
  at the creation. Undo is the rare path — a failure, or a test — and exactness matters
  more there than the microseconds.
- **The limit is checked whole for a chain.** A pool with one position left must not end
  with the text of a pair whose `NameAndType` entry did not fit; `nameAndType` and the two
  copies count what they need — one entry, plus one for each text the pool lacks — and
  refuse before the first link is added.

## Source Files

- src/main/java/annotate4j/classfile/pool/PoolEditor.java - the editor of the constant pool of one class file: the operations, the invariants, the indexes, the roles and the undo log
- src/test/java/annotate4j/classfile/pool/PoolEditorTest.java - TestNG test: the operations on compiled classes and on the fixtures of shared entries of plan task 1.3 — `utf8`, `nameAndType`, the copies, `setClassName`, `redirect`, `setText` refused and allowed, the roles following the redirects, a malformed entry and a no-op
- src/test/java/annotate4j/classfile/pool/PoolEditorLimitTest.java - TestNG test: a full pool and a pool with one position left, the lookups that do not walk the pool, and the indexes 32 768 and 65 534 through a scalar field, a list and an array, with the `ldc` operands 128 and 255
- src/test/java/annotate4j/classfile/pool/PoolEditorUndoTest.java - TestNG test: the undo log after a sequence of every kind of edit, and the rollback after an operation that fails in the middle of a sequence
- src/test/java/annotate4j/classfile/pool/FullPool.java - the fixture of a full pool, built byte by byte
- src/test/java/annotate4j/classfile/tests/corpus/PoolEditorCorpusTest.java - TestNG test over the corpus: every class entry and every type text of 1 297 class files of snakeyaml, jackson-core and guava set to what it already says, every other text refused, a descriptor really changed and found again, and the source written back after the undo
- src/main/java/annotate4j/classfile/link/FileSites.java - what the linker found in a class file: the roles the editor is created with
- src/main/java/annotate4j/classfile/link/ReferenceSite.java - the site `redirect` points at another entry
- src/main/java/annotate4j/classfile/utils/ModifiedUtf8.java - the encoding of the texts the editor writes

---

*Last updated: 2026-12-08*
*Areas: annotate4j.classfile.pool*
