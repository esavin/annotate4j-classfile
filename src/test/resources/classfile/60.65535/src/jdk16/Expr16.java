package jdk16;

/** Sealed interface with a record and two final classes as permitted subclasses. */
public sealed interface Expr16 {
    int eval();

    record Const(int value) implements Expr16 {
        @Override
        public int eval() {
            return value;
        }
    }

    final class Add implements Expr16 {
        private final Expr16 left;
        private final Expr16 right;

        public Add(Expr16 left, Expr16 right) {
            this.left = left;
            this.right = right;
        }

        @Override
        public int eval() {
            return left.eval() + right.eval();
        }
    }

    final class Neg implements Expr16 {
        private final Expr16 arg;

        public Neg(Expr16 arg) {
            this.arg = arg;
        }

        @Override
        public int eval() {
            return -arg.eval();
        }
    }
}
