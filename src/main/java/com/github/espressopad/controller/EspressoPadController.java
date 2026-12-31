package com.github.espressopad.controller;

import com.github.espressopad.autocomplete.JShellIntelligence;
import com.github.espressopad.execution.ScriptEnvironment;
import com.github.espressopad.execution.ScriptRunner;
import com.github.espressopad.io.ConsoleInputStream;
import com.github.espressopad.io.ConsoleOutputStream;
import com.github.espressopad.models.ViewModel;
import com.github.espressopad.runtime.Dump;
import com.github.espressopad.syntax.SyntaxChecker;
import com.github.espressopad.syntax.SyntaxNoticeParser;
import com.github.espressopad.utils.SerializationUtilities;
import com.github.espressopad.views.components.FileTree;
import com.github.espressopad.views.components.MessageConsole;
import com.github.espressopad.views.components.TextEditor;
import jdk.jshell.JShell;
import org.fife.ui.autocomplete.AutoCompletion;
import org.fife.ui.autocomplete.CompletionProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.xhtmlrenderer.simple.XHTMLPanel;
import org.xhtmlrenderer.simple.extend.XhtmlNamespaceHandler;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.PrintStream;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class EspressoPadController implements ScriptEnvironment {
    /**
     * Only ever receives declarations, for autocomplete and documentation. User code runs elsewhere.
     */
    private final JShell analysisShell = JShell.builder().out(null).in(null).err(null).build();
    private final Logger logger = LoggerFactory.getLogger(EspressoPadController.class);
    private final JShellIntelligence intelligence = new JShellIntelligence(this.analysisShell);
    private final CompletionProvider provider = this.intelligence.createCompletionProvider();
    private final SerializationUtilities handler = new SerializationUtilities();
    private final ResourceBundle resourceBundle = ResourceBundle.getBundle("messages", Locale.getDefault());
    private final ExecutorService runExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "espressopad-runner");
        t.setDaemon(true);
        return t;
    });

    private final SyntaxChecker syntaxChecker = new SyntaxChecker(this.analysisShell.sourceCodeAnalysis());
    private final ScriptRunner runner = new ScriptRunner(this::addArtifactsAndImports);

    public void initializeAnalysisShell() {
        this.addArtifactsAndImports(this.analysisShell);
    }

    private void addArtifactsAndImports(JShell target) {
        if (Files.exists(this.handler.getArtifactFile())) {
            for (String s : this.handler.parseArtifactXml())
                target.addToClasspath(s);
        }
        if (!Files.exists(this.handler.getImportsFile()))
            this.handler.writeImportXml(List.of("java.util.stream.*", "java.util.*", "java.io.*"));
        // JShell.eval accepts one snippet at a time, so each import is evaluated separately.
        for (String name : this.handler.parseImportXml())
            target.eval(String.format("import %s;", name));
        this.addDump(target);
    }

    /**
     * Makes dump(value) available to scripts without any import.
     */
    private void addDump(JShell target) {
        try {
            Path location = Path.of(Dump.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            target.addToClasspath(location.toString());
            target.eval("import static " + Dump.class.getName() + ".dump;");
        } catch (URISyntaxException e) {
            this.logger.error(e.toString(), e);
        }
    }

    @Override
    public void addToClasspath(String path) {
        this.analysisShell.addToClasspath(path);
    }

    @Override
    public void updateImports(List<String> imports) {
        this.analysisShell.imports()
                .filter(snippet -> !snippet.isStatic() && !imports.contains(snippet.fullname()))
                .collect(java.util.stream.Collectors.toList())
                .forEach(this.analysisShell::drop);
        for (String name : imports)
            this.analysisShell.eval(String.format("import %s;", name));
    }

    public void setupTextChangeListener(ViewModel viewModel) {
        TextEditor textEditor = viewModel.getTextEditor();
        AutoCompletion ac = new AutoCompletion(this.provider);
        ac.setAutoCompleteEnabled(true);
        ac.setAutoActivationEnabled(true);
        ac.setShowDescWindow(true);
        ac.setAutoCompleteSingleChoices(false);
        ac.setDescriptionWindowSize(480, 280);
        ac.install(textEditor);
        textEditor.addParser(new SyntaxNoticeParser(this.syntaxChecker));
        textEditor.addCaretListener(event -> this.setupCaretChangeEvent(viewModel));
        textEditor.getDocument().addDocumentListener(new DirtyStateListener(textEditor));
        this.setupHoverDocumentation(textEditor);
    }

    private void setupCaretChangeEvent(ViewModel viewModel) {
        TextEditor textEditor = viewModel.getTextEditor();
        viewModel.getStatusBar().setCharacterPosition(String.format("%d:%d", textEditor.getCaretLineNumber() + 1, textEditor.getCaretOffsetFromLineStart() + 1));
    }

    private void setupHoverDocumentation(TextEditor textEditor) {
        // A supplier is only consulted when a tooltip is about to show, not on every mouse movement.
        ToolTipManager.sharedInstance().registerComponent(textEditor);
        textEditor.setToolTipSupplier((area, event) ->
                this.intelligence.getToolTipText(area, area.viewToModel2D(event.getPoint())));
    }

    public Path setupTreeMouseListener(FileTree fileTree, MouseEvent event) {
        int selRow = fileTree.getRowForLocation(event.getX(), event.getY());
        TreePath selPath = fileTree.getPathForLocation(event.getX(), event.getY());
        if (selRow != -1 && selPath != null) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) selPath.getLastPathComponent();
            fileTree.setSelectionPath(selPath);
            JPopupMenu contextMenu = new JPopupMenu();
            JMenuItem refreshMenuItem = new JMenuItem(this.resourceBundle.getString("refresh.tree"));
            refreshMenuItem.addActionListener(e -> fileTree.refreshTree());
            contextMenu.add(refreshMenuItem);
            Path path = Path.of(String.valueOf(node));
            if (!Files.isDirectory(path)) {
                if (SwingUtilities.isRightMouseButton(event)) {
                    JMenuItem renameMenuItem = new JMenuItem(this.resourceBundle.getString("rename.file2"));
                    renameMenuItem.addActionListener(e -> this.renameFile(fileTree, path));
                    contextMenu.add(renameMenuItem);
                    JMenuItem deleteMenuItem = new JMenuItem(this.resourceBundle.getString("delete.file2"));
                    deleteMenuItem.addActionListener(e -> this.deleteFile(fileTree, path));
                    contextMenu.add(deleteMenuItem);
                    JMenuItem openFileLocationMenuItem = new JMenuItem(this.resourceBundle.getString("open.file.location"));
                    openFileLocationMenuItem.addActionListener(e -> this.openFileLocation(path));
                    contextMenu.add(openFileLocationMenuItem);
                    contextMenu.show(fileTree, event.getX(), event.getY());
                } else if (event.getClickCount() == 2) return path;
            } else if (SwingUtilities.isRightMouseButton(event)) {
                JMenuItem openFileLocationMenuItem = new JMenuItem(this.resourceBundle.getString("open.file.location"));
                openFileLocationMenuItem.addActionListener(e -> this.openFileLocation(path));
                contextMenu.add(openFileLocationMenuItem);
                contextMenu.show(fileTree, event.getX(), event.getY());
            }
        }
        return null;
    }

    private void renameFile(FileTree fileTree, Path path) {
        Object newName = JOptionPane.showInputDialog(
                JOptionPane.getFrameForComponent(fileTree),
                String.format(this.resourceBundle.getString("rename.s"), path.getFileName()),
                this.resourceBundle.getString("rename.file"),
                JOptionPane.QUESTION_MESSAGE,
                UIManager.getIcon("OptionPane.questionIcon"),
                null,
                path.getFileName()
        );
        String s = String.valueOf(newName);
        try {
            if (newName != null && !s.isBlank()) {
                Files.move(path, path.getParent().resolve(s));
                fileTree.refreshTree();
            }
        } catch (IOException e) {
            this.showError(fileTree, "rename.file", e);
        }
    }

    private void deleteFile(FileTree fileTree, Path path) {
        try {
            if (JOptionPane.showConfirmDialog(
                    JOptionPane.getFrameForComponent(fileTree),
                    String.format(this.resourceBundle.getString("delete.file.s"), path.getFileName()),
                    this.resourceBundle.getString("delete.file"),
                    JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) {
                Files.delete(path);
                fileTree.refreshTree();
            }
        } catch (IOException e) {
            this.showError(fileTree, "delete.file", e);
        }
    }

    private void showError(Component parent, String titleKey, Exception e) {
        this.logger.error(e.toString(), e);
        JOptionPane.showMessageDialog(
                JOptionPane.getFrameForComponent(parent),
                e.toString(),
                this.resourceBundle.getString(titleKey),
                JOptionPane.ERROR_MESSAGE
        );
    }

    private void openFileLocation(Path path) {
        try {
            if (!Files.isDirectory(path))
                Desktop.getDesktop().open(path.getParent().toFile());
            else Desktop.getDesktop().open(path.toFile());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * @param runButtons  disabled while the script runs
     * @param stopButtons enabled while the script runs
     */
    public void run(ViewModel viewModel, AbstractButton[] runButtons, AbstractButton[] stopButtons) {
        setRunning(runButtons, stopButtons, true);
        String code = viewModel.getTextEditor().getText();
        XHTMLPanel resultView = viewModel.getResultView();
        resultView.setDocumentFromString("<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                                         + "<html xmlns=\"http://w3.org\"><head/><body></body></html>", null, new XhtmlNamespaceHandler());

        JProgressBar progressBar = viewModel.getStatusBar().getProgressBar();
        progressBar.setIndeterminate(true);
        viewModel.getStatusBar().setStatusLabel(this.resourceBundle.getString("running"));
        MessageConsole stderrConsole = new MessageConsole(resultView);
        MessageConsole stdoutConsole = new MessageConsole(resultView);
        this.runner.reset();

        this.runExecutor.submit(() -> {
            try (ConsoleOutputStream consoleOutputStream = stdoutConsole.redirectOut(Color.black);
                 ConsoleOutputStream consoleErrorStream = stderrConsole.redirectErr(new Color(0xB22222));
                 ConsoleInputStream consoleInputStream = new ConsoleInputStream(viewModel.getStatusBar());
                 PrintStream out = new PrintStream(consoleOutputStream, true);
                 PrintStream errStream = new PrintStream(consoleErrorStream, true)) {

                this.runner.execute(code, consoleInputStream, out, errStream);
            } catch (IOException | RuntimeException e) {
                // Nobody reads the Future, so anything not logged here would disappear silently.
                this.logger.error(this.resourceBundle.getString("evaluation.error"), e);
            } finally {
                SwingUtilities.invokeLater(() -> {
                    progressBar.setValue(progressBar.getMinimum());
                    progressBar.setIndeterminate(false);
                    viewModel.getStatusBar().setStatusLabel(this.resourceBundle.getString("ready"));
                    setRunning(runButtons, stopButtons, false);
                });
            }
        });
    }

    private static void setRunning(AbstractButton[] runButtons, AbstractButton[] stopButtons, boolean running) {
        for (AbstractButton button : runButtons)
            button.setEnabled(!running);
        for (AbstractButton button : stopButtons)
            button.setEnabled(running);
    }

    public void stop() {
        this.runner.stop();
    }

    public void close() {
        this.runner.stop();
        this.runExecutor.shutdownNow();
        this.analysisShell.close();
    }

    private static class DirtyStateListener implements DocumentListener {
        private final TextEditor textEditor;

        DirtyStateListener(TextEditor textEditor) {
            this.textEditor = textEditor;
        }

        @Override
        public void insertUpdate(DocumentEvent e) {
            this.textEditor.setDirty(true);
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            this.textEditor.setDirty(true);
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            // Attribute changes only; the text is unchanged.
        }
    }
}
