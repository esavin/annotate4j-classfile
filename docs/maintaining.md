# Keeping This Map Current

Short rules for you — a person or a coding agent who edits this map directly,
alongside code changes. You do not replay history commit by commit; you change
code and keep its map true in the same change.

This file is generic vibedocing methodology. `bootstrap.sh --force` refreshes it,
so do not customize it for one project. The pipeline agent may read it but never
edit it; like `update-documents.md`, it is maintained by people.

## What the map is

- `PROJECT.md` is the navigation hub. It links every function doc, design doc or module index.
- `functions/` says what the project can do and how to use it.
- `design/` says how and why it is built.
- [`update-documents.md`](./update-documents.md) is the full methodology and doc template reference.
- [`project-conventions.md`](./project-conventions.md) holds this project's stack and path rules.

## When to touch the map

- A change that adds no capability and does not alter described behavior does not touch the docs
  (most refactors, formatting, test changes, dependency bumps, and behavior-preserving bug fixes).
- If your change alters described behavior, rewrite the affected paragraph in place.
  State how things work after your change and delete what it supersedes.
  Never append a paragraph about the change.
- A new capability gets a new function doc, or an update to an existing one covering that
  capability cluster, following the function template in `update-documents.md`.
- An architecture change (a new component, service, storage model or major mechanism) gets a
  new or updated design doc by the design template.
- Keep the hub navigation complete: link every new doc from `PROJECT.md` in the matching section,
  or from its module index linked there, and drop links to docs you removed.
- When source files are renamed or deleted, update or remove every citation of them.

## State, not history

- Every doc describes how the project works now, as a reader meeting it for the first time sees it.
- Never write plan, task, issue, ticket or stage numbers.
- Never write "previously", "now", "no longer", "formerly" or "used to" to narrate a change.
- Never write commit hashes, run logs, or measurements from a particular run.
- Work progress and the story of a change belong in commit messages and pull requests.
- The Sync Status section of `PROJECT.md` is maintained by the pipeline; leave its markers alone.

## Budget, level and precision

- Keep every function or design doc under the size limit `validation.doc_max_chars`
  (default 20,000 characters; `0` means no limit), set in the pipeline `vibedocing/config.json`.
- Near the limit, condense the prose or split the topic into a module group instead of appending;
  an already over-budget doc can be rewritten by `run.sh --condense <doc>` or, on a repo's
  `docs/` directory, `python3 -m vibe_agent.condense` (see GUIDE.md, "Condensing oversized docs").
- One sentence, one thought. As a habit, keep a sentence to roughly 40 words at most.
- Function docs describe usage: what a caller can do, inputs, options and results.
  Private methods, internal mechanisms and measurements belong in `design/` docs or nowhere.
- Never write numbers that change with the code by hand: test counts, rule counts, file counts.
  Say what is checked or how many kinds exist, not how many tests passed this week.
- Copy identifiers, class and method names, signatures, option keys and config keys verbatim
  from the source. Read the source first; never write them from memory.
- Write source paths verbatim from the repository, relative to the repository root.
  Example: `src/<module>/app.py`. Never use absolute paths or the clone's folder name.

## Before committing

Run the validator on the map before you commit your code and docs together. From any checkout
of the vibedocing tooling (a workspace or a plain clone), run `vibedocing/validate.sh`
or `python3 -m vibe_agent.validate`:

```bash
./vibedocing/validate.sh --docs <docs> --tree <repo>
PYTHONPATH=vibedocing python3 -m vibe_agent.validate --docs-root <docs> --worktree <repo>
```

`<docs>` is the docs root (`agent/project` by default) and `<repo>` is the project checkout.
Both take the same flags (`--hub README.md` for a `docs/README.md` hub); a non-zero exit
code means errors to fix. `./vibedocing/run.sh --validate` works in a bootstrapped workspace.
See `GUIDE.md` (section "Validation (quality gate)") for CI and git hook examples.

## DO / DON'T

DO:
- edit docs in the same commit or pull request as the code change
- rewrite an affected paragraph in place to state the current behavior
- leave docs untouched when nothing documented changed
- copy identifiers and repository-root-relative paths straight from the source
- keep `PROJECT.md` links complete and run the validator before committing

DON'T:
- append a paragraph about what your task, plan or stage changed
- mention task, issue or plan numbers, commit hashes, or "previously" / "now" / "no longer"
- write test counts, rule counts or timings from a particular run
- put private methods or internal machinery into a `functions/` doc
- keep appending to a doc that is already near the size limit
