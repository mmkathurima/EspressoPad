package com.github.espressopad.autocomplete;

import com.github.espressopad.syntax.LexicalScan;
import com.sun.source.tree.*;
import com.sun.source.util.JavacTask;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;

import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URI;
import java.util.*;

/**
 * Answers the questions about the caret position that JShell cannot: whether it is inside
 * a string or comment, and which local variables are in scope there.
 */
final class CaretContext {
    private static final String MARKER = "__caret__";
    private static final JavaCompiler COMPILER = ToolProvider.getSystemJavaCompiler();
    private static final StandardJavaFileManager FILE_MANAGER =
            COMPILER.getStandardFileManager(null, null, null);

    private CaretContext() {
    }

    /** True if the end of {@code code} lies inside a string, char literal, text block or comment. */
    static boolean endsInLiteralOrComment(String code) {
        return LexicalScan.of(code).endsInLiteralOrComment();
    }

    /**
     * The variables (locals, loop variables, parameters, pattern bindings, fields) visible at the
     * end of {@code code}, which may be unfinished, mapped to their declared types.
     *
     * @param code source up to, but excluding, the identifier currently being typed
     */
    static Map<String, String> variablesInScope(String code) {
        LexicalScan scan = LexicalScan.of(code);
        if (scan.endsInLiteralOrComment()) {
            return Collections.emptyMap();
        }

        // Close every open bracket so javac can recover a useful tree.
        StringBuilder body = new StringBuilder(code).append(' ').append(MARKER).append("()");
        for (char bracket : scan.openBrackets()) {
            body.append(bracket == '(' ? ")" : bracket == '[' ? "]" : ";}");
        }
        body.append(';');

        Map<String, String> names = new LinkedHashMap<>();
        // A snippet is either a statement or a class member, so try it as both.
        collect("class W__ { void m__() {" + body + "\n}}", names);
        collect("class W__ {" + body + "\n}", names);
        return names;
    }

    private static void collect(String source, Map<String, String> names) {
        JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///W__.java"), JavaFileObject.Kind.SOURCE) {
            @Override
            public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                return source;
            }
        };
        JavacTask task = (JavacTask) COMPILER.getTask(null, FILE_MANAGER, diagnostic -> {
        }, Collections.singleton("-proc:none"), null, Collections.singleton(file));
        try {
            for (CompilationUnitTree unit : task.parse()) {
                new MarkerFinder(names).scan(unit, null);
            }
        } catch (IOException e) {
            // The source is in memory; if parsing fails we simply offer no local names.
        }
    }

    private static final class MarkerFinder extends TreePathScanner<Void, Void> {
        private final Map<String, String> names;

        MarkerFinder(Map<String, String> names) {
            this.names = names;
        }

        @Override
        public Void visitErroneous(ErroneousTree node, Void unused) {
            return scan(node.getErrorTrees(), unused);
        }

        @Override
        public Void visitMethodInvocation(MethodInvocationTree node, Void unused) {
            if (node.getMethodSelect().toString().equals(MARKER)) {
                collectVisible(getCurrentPath());
            }
            return super.visitMethodInvocation(node, unused);
        }

        /** Walks outwards from the caret, adding what each enclosing construct declares. */
        private void collectVisible(TreePath path) {
            for (TreePath p = path; p.getParentPath() != null; p = p.getParentPath()) {
                Tree child = p.getLeaf();
                Tree node = p.getParentPath().getLeaf();
                switch (node.getKind()) {
                    case BLOCK:
                        addPreceding(((BlockTree) node).getStatements(), child);
                        break;
                    case CASE:
                        List<? extends StatementTree> statements = ((CaseTree) node).getStatements();
                        if (statements != null) addPreceding(statements, child);
                        break;
                    case CLASS:
                        ((ClassTree) node).getMembers().forEach(this::addIfVariable);
                        break;
                    case METHOD:
                        ((MethodTree) node).getParameters().forEach(this::addIfVariable);
                        break;
                    case LAMBDA_EXPRESSION:
                        ((LambdaExpressionTree) node).getParameters().forEach(this::addIfVariable);
                        break;
                    case FOR_LOOP:
                        ((ForLoopTree) node).getInitializer().forEach(this::addIfVariable);
                        break;
                    case ENHANCED_FOR_LOOP:
                        addIfVariable(((EnhancedForLoopTree) node).getVariable());
                        break;
                    case TRY:
                        ((TryTree) node).getResources().forEach(this::addIfVariable);
                        break;
                    case CATCH:
                        addIfVariable(((CatchTree) node).getParameter());
                        break;
                    case IF:
                        if (child == ((IfTree) node).getThenStatement()) {
                            addBindings(((IfTree) node).getCondition());
                        }
                        break;
                    case CONDITIONAL_AND:
                        if (child == ((BinaryTree) node).getRightOperand()) {
                            addBindings(((BinaryTree) node).getLeftOperand());
                        }
                        break;
                    default:
                        break;
                }
            }
        }

        private void addPreceding(List<? extends StatementTree> statements, Tree child) {
            for (StatementTree statement : statements) {
                if (statement == child) return;
                addIfVariable(statement);
            }
        }

        private void addIfVariable(Tree tree) {
            if (tree instanceof VariableTree) {
                String name = ((VariableTree) tree).getName().toString();
                if (!name.isEmpty() && Character.isJavaIdentifierStart(name.charAt(0))) {
                    Tree type = ((VariableTree) tree).getType();
                    String declared = type == null ? "" : type.toString();
                    // Inferred and missing types are both written as "var".
                    names.putIfAbsent(name, declared.isEmpty() || declared.startsWith("/*") ? "var" : declared);
                }
            }
        }

        /** Pattern variables, as in {@code o instanceof String s}. */
        private void addBindings(Tree condition) {
            new TreeScanner<Void, Void>() {
                @Override
                public Void visitVariable(VariableTree node, Void unused) {
                    addIfVariable(node);
                    return null;
                }

                @Override
                public Void visitLambdaExpression(LambdaExpressionTree node, Void unused) {
                    return null;
                }
            }.scan(condition, null);
        }
    }
}
