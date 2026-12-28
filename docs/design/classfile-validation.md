# Class File Validation Design

The design of the `annotate4j.classfile.validation` package: a rule interface with one hook per item
of the model, one walk that visits the loaded `ClassFile` in file order and calls the matching hook
of every rule, and a per-validation context that answers the rules' questions about the file without
throwing. The validator itself only owns the rule list; the violations are collected by the context
and handed back as an immutable list.

## Documents

- [Rule Engine and Walk Design](./classfile-validation/01-rule-engine-and-walk.md) - the validator, the walk, the rule interface, the context and the violation record, with the decisions behind them
