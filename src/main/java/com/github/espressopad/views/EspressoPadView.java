package com.github.espressopad.views;

import bibliothek.gui.DockFrontend;
import bibliothek.gui.Dockable;
import bibliothek.gui.dock.DefaultDockable;
import bibliothek.gui.dock.SplitDockStation;
import bibliothek.gui.dock.event.DockFrontendAdapter;
import bibliothek.gui.dock.station.split.SplitDockProperty;
import bibliothek.gui.dock.util.Priority;
import bibliothek.gui.dock.util.color.ColorManager;
import com.github.espressopad.controller.EspressoPadController;
import com.github.espressopad.controller.TextEditorController;
import com.github.espressopad.models.SettingsModel;
import com.github.espressopad.models.ViewModel;
import com.github.espressopad.utils.SerializationUtilities;
import com.github.espressopad.utils.Utilities;
import com.github.espressopad.views.components.FileTree;
import com.github.espressopad.views.components.StatusBar;
import com.github.espressopad.views.components.TextEditor;
import com.github.espressopad.views.components.tab.DnDTabbedPane;
import org.fife.ui.rsyntaxtextarea.Theme;
import org.kordamp.ikonli.fontawesome5.FontAwesomeRegular;
import org.kordamp.ikonli.fontawesome5.FontAwesomeSolid;
import org.kordamp.ikonli.swing.FontIcon;
import org.xhtmlrenderer.simple.XHTMLPanel;

import javax.swing.*;
import javax.swing.border.CompoundBorder;
import javax.swing.event.ChangeEvent;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.*;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

public class EspressoPadView extends JPanel {
    private final EspressoPadController controller = new EspressoPadController();
    private static final AtomicInteger tabCounter = new AtomicInteger(1);
    private final DnDTabbedPane tabPane = new DnDTabbedPane();
    private final JToolBar toolBar = new JToolBar();
    private final JMenuBar menuBar = new JMenuBar();
    private JButton runBtn;
    private JMenuItem runMenuItem;
    private JButton stopBtn;
    private JMenuItem stopMenuItem;
    private final List<ViewModel> viewModels = new ArrayList<>();
    private final TextEditorController editorController = new TextEditorController();
    private final SerializationUtilities handler = new SerializationUtilities();
    private final JFrame frame;
    private boolean ignoreTabChanges = false;
    private SettingsModel settings;
    private final ResourceBundle resourceBundle = ResourceBundle.getBundle("messages", Locale.getDefault());
    private FileTree fileTree;
    private final Color activeTabColor = new Color(0x7A8A99);


    public EspressoPadView(JFrame frame) {
        this.frame = frame;
        // Closing is handled by exit(), which the user can cancel.
        this.frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        this.frame.addWindowListener(new WindowClosingListener());
        this.settings = this.handler.parseSettingsXml();
        try {
            if (this.settings != null) {
                String laf = this.settings.getLookAndFeel();
                UIManager.setLookAndFeel(laf);
                SwingUtilities.updateComponentTreeUI(this.tabPane);
            }
        } catch (UnsupportedLookAndFeelException | ClassNotFoundException | InstantiationException |
                 IllegalAccessException ioe) {
            throw new RuntimeException(ioe);
        }
        this.createTab();
        this.addTabButton();
        this.setupInterface();
        this.setupMiddleMouseListener();
        this.controller.initializeAnalysisShell();
    }

    private void setupInterface() {
        this.setupDocking();
        this.setupMenuBar();
        this.setupToolBar();
    }

    private void setupDocking() {
        DockFrontend frontend = new DockFrontend(this.frame);
        ColorManager colors = frontend.getController().getColors();
        colors.put(Priority.CLIENT, "title.active.left", this.activeTabColor);
        colors.put(Priority.CLIENT, "title.active.right", this.activeTabColor);
        SplitDockStation splitDockStation = new SplitDockStation();
        frontend.addRoot("root", splitDockStation);
        this.fileTree = new FileTree(Utilities.validateDefaultDirectory());
        this.fileTree.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                Path file = EspressoPadView.this.controller.setupTreeMouseListener(EspressoPadView.this.fileTree, e);
                if (file != null) {
                    EspressoPadView.this.openFile(file);
                }
            }
        });
        DefaultDockable fileTreeDockable = Utilities.createDockable(
                new JScrollPane(this.fileTree),
                this.resourceBundle.getString("files")
        );
        fileTreeDockable.setTitleIcon(FontIcon.of(FontAwesomeRegular.FILE, 15));
        frontend.addDockable("fileTree", fileTreeDockable);
        frontend.setHideable(fileTreeDockable, true);
        frontend.addFrontendListener(new FrontendAdapter(fileTreeDockable, frontend));
        splitDockStation.drop(fileTreeDockable, new SplitDockProperty(0, 0, .25, 1));
        DefaultDockable tabPaneDockable = Utilities.createDockable(this.tabPane, this.resourceBundle.getString("workspace"));
        tabPaneDockable.setTitleIcon(FontIcon.of(FontAwesomeRegular.FILE, 11));
        frontend.addDockable("results", tabPaneDockable);
        frontend.setHideable(tabPaneDockable, false);
        splitDockStation.drop(tabPaneDockable, new SplitDockProperty(0.25, 0, .75, 1));
        this.setLayout(new BorderLayout());
        this.add(splitDockStation, BorderLayout.CENTER);
    }

    private void setupTextEditorAppearance(TextEditor textEditor) {
        try {
            this.settings = this.handler.parseSettingsXml();
            if (this.settings == null) return;
            String themeLocation = this.settings.getTheme();
            Font font = this.settings.getFont();
            boolean wordWrap = this.settings.isWordWrap();
            textEditor.setLineWrap(wordWrap);
            try (InputStream in = this.getClass().getResourceAsStream(themeLocation)) {
                if (in != null)
                    Theme.load(in).apply(textEditor);
            }
            // Applied after the theme, which would otherwise replace the chosen font.
            textEditor.setFont(font);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void setupToolBar() {
        JButton newFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.FILE, 15));
        newFileBtn.setToolTipText(this.resourceBundle.getString("new.file"));
        newFileBtn.addActionListener(event -> this.createTab());
        this.toolBar.add(newFileBtn);

        JButton openFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.FOLDER_OPEN, 15));
        openFileBtn.setToolTipText(this.resourceBundle.getString("open.file"));
        openFileBtn.addActionListener(event -> this.openFile());
        this.toolBar.add(openFileBtn);

        JButton saveFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.SAVE, 15));
        saveFileBtn.setToolTipText(this.resourceBundle.getString("save"));
        saveFileBtn.addActionListener(event -> this.saveFile());
        this.toolBar.add(saveFileBtn);

        this.toolBar.addSeparator();

        JButton undoFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.UNDO, 15));
        undoFileBtn.setToolTipText(this.resourceBundle.getString("undo"));
        undoFileBtn.addActionListener(event -> this.editorController.undo(this.getCurrentTextEditor()));
        this.toolBar.add(undoFileBtn);

        JButton redoFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.REDO, 15));
        redoFileBtn.setToolTipText(this.resourceBundle.getString("redo"));
        redoFileBtn.addActionListener(event -> this.editorController.redo(this.getCurrentTextEditor()));
        this.toolBar.add(redoFileBtn);

        this.toolBar.addSeparator();

        JButton cutFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.CUT, 15));
        cutFileBtn.setToolTipText(this.resourceBundle.getString("cut"));
        cutFileBtn.addActionListener(event -> this.editorController.cut(this.getCurrentTextEditor()));
        this.toolBar.add(cutFileBtn);

        JButton copyFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.COPY, 15));
        copyFileBtn.setToolTipText(this.resourceBundle.getString("copy"));
        copyFileBtn.addActionListener(event -> this.editorController.copy(this.getCurrentTextEditor()));
        this.toolBar.add(copyFileBtn);

        JButton pasteFileBtn = new JButton(FontIcon.of(FontAwesomeSolid.PASTE, 15));
        pasteFileBtn.setToolTipText(this.resourceBundle.getString("paste"));
        pasteFileBtn.addActionListener(event -> this.editorController.paste(this.getCurrentTextEditor()));
        this.toolBar.add(pasteFileBtn);

        this.toolBar.addSeparator();

        JButton findBtn = new JButton(FontIcon.of(FontAwesomeSolid.SEARCH, 15));
        findBtn.setToolTipText(this.resourceBundle.getString("find"));
        findBtn.addActionListener(event -> this.editorController.findAction(this.getCurrentView()));
        this.toolBar.add(findBtn);

        this.toolBar.addSeparator();

        this.runBtn = new JButton(FontIcon.of(FontAwesomeSolid.PLAY, 15));
        this.runBtn.setToolTipText(this.resourceBundle.getString("run"));
        this.runBtn.addActionListener(event -> this.run());
        this.toolBar.add(this.runBtn);

        this.stopBtn = new JButton(FontIcon.of(FontAwesomeSolid.STOP, 15));
        this.stopBtn.setToolTipText(this.text("stop", "Stop"));
        this.stopBtn.addActionListener(event -> this.controller.stop());
        this.stopBtn.setEnabled(false);
        this.toolBar.add(this.stopBtn);

        this.toolBar.addSeparator();

        this.add(this.toolBar, BorderLayout.NORTH);
    }

    private void setupMenuBar() {
        JMenu fileMenu = new JMenu(this.resourceBundle.getString("file"));
        int ctrlDownMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

        JMenuItem newFileItem = new JMenuItem(this.resourceBundle.getString("new.file"));
        newFileItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N, ctrlDownMask));
        newFileItem.setMnemonic('N');
        newFileItem.addActionListener(event -> this.createTab());
        fileMenu.add(newFileItem);

        JMenuItem openFileItem = new JMenuItem(this.resourceBundle.getString("open.file"));
        openFileItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_O, ctrlDownMask));
        openFileItem.setMnemonic('O');
        openFileItem.addActionListener(event -> this.openFile());
        fileMenu.add(openFileItem);

        fileMenu.add(new JSeparator());

        JMenuItem saveFileItem = new JMenuItem(this.resourceBundle.getString("save.file"));
        saveFileItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_S, ctrlDownMask));
        saveFileItem.setMnemonic('S');
        saveFileItem.addActionListener(event -> this.saveFile());
        fileMenu.add(saveFileItem);

        JMenuItem saveAsFileItem = new JMenuItem(this.resourceBundle.getString("save.file.as"));
        saveAsFileItem.setAccelerator(
                KeyStroke.getKeyStroke(KeyEvent.VK_S, ctrlDownMask | InputEvent.SHIFT_DOWN_MASK)
        );
        saveAsFileItem.setMnemonic('A');
        saveAsFileItem.addActionListener(event -> this.saveFileAs());
        fileMenu.add(saveAsFileItem);

        fileMenu.add(new JSeparator());

        JMenuItem closeFileItem = new JMenuItem(this.resourceBundle.getString("close.file"));
        closeFileItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_W, ctrlDownMask));
        closeFileItem.setMnemonic('C');
        closeFileItem.addActionListener(event -> this.removeCurrentTab());
        fileMenu.add(closeFileItem);

        fileMenu.add(new JSeparator());

        JMenuItem exitItem = new JMenuItem(this.resourceBundle.getString("exit"));
        exitItem.setMnemonic('x');
        exitItem.addActionListener(event -> this.exit());
        fileMenu.add(exitItem);

        JMenu editMenu = new JMenu(this.resourceBundle.getString("edit"));
        JMenuItem undoItem = new JMenuItem(this.resourceBundle.getString("undo"));
        undoItem.setMnemonic('u');
        undoItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Z, ctrlDownMask));
        undoItem.addActionListener(event -> this.editorController.undo(this.getCurrentTextEditor()));
        editMenu.add(undoItem);

        JMenuItem redoItem = new JMenuItem(this.resourceBundle.getString("redo"));
        redoItem.setMnemonic('r');
        redoItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Y, ctrlDownMask));
        redoItem.addActionListener(event -> this.editorController.redo(this.getCurrentTextEditor()));
        editMenu.add(redoItem);

        editMenu.add(new JSeparator());

        JMenuItem cutItem = new JMenuItem(this.resourceBundle.getString("cut"));
        cutItem.setMnemonic('t');
        cutItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_X, ctrlDownMask));
        cutItem.addActionListener(event -> this.editorController.cut(this.getCurrentTextEditor()));
        editMenu.add(cutItem);

        JMenuItem copyItem = new JMenuItem(this.resourceBundle.getString("copy"));
        copyItem.setMnemonic('c');
        copyItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_C, ctrlDownMask));
        copyItem.addActionListener(event -> this.editorController.copy(this.getCurrentTextEditor()));
        editMenu.add(copyItem);

        JMenuItem pasteItem = new JMenuItem(this.resourceBundle.getString("paste"));
        pasteItem.setMnemonic('p');
        pasteItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_V, ctrlDownMask));
        pasteItem.addActionListener(event -> this.editorController.paste(this.getCurrentTextEditor()));
        editMenu.add(pasteItem);

        editMenu.add(new JSeparator());

        JMenuItem findItem = new JMenuItem(this.resourceBundle.getString("find"));
        findItem.setMnemonic('f');
        findItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F, ctrlDownMask));
        findItem.addActionListener(event -> this.editorController.findAction(this.getCurrentView()));
        editMenu.add(findItem);

        JMenuItem replaceItem = new JMenuItem(this.resourceBundle.getString("replace"));
        replaceItem.setMnemonic('e');
        replaceItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_R, ctrlDownMask));
        replaceItem.addActionListener(event -> this.editorController.replaceAction(this.getCurrentView()));
        editMenu.add(replaceItem);

        editMenu.add(new JSeparator());

        JMenuItem selectAllItem = new JMenuItem(this.resourceBundle.getString("select.all"));
        selectAllItem.setMnemonic('a');
        selectAllItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_A, ctrlDownMask));
        selectAllItem.addActionListener(event -> this.editorController.selectAll(this.getCurrentTextEditor()));
        editMenu.add(selectAllItem);

        JMenuItem goToLineItem = new JMenuItem(this.resourceBundle.getString("go.to.line"));
        goToLineItem.setMnemonic('g');
        goToLineItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_G, ctrlDownMask));
        goToLineItem.addActionListener(event -> this.editorController.setupGoToLine(this.getCurrentTextEditor()));
        editMenu.add(goToLineItem);

        JMenuItem duplicateSelectionItem = new JMenuItem(this.resourceBundle.getString("duplicate"));
        duplicateSelectionItem.setMnemonic('d');
        duplicateSelectionItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_T, ctrlDownMask));
        duplicateSelectionItem.addActionListener(event ->
                this.editorController.duplicateSelectionAction(this.getCurrentTextEditor()));
        editMenu.add(duplicateSelectionItem);

        JMenuItem reformatSelectionItem = new JMenuItem(this.resourceBundle.getString("reformat"));
        reformatSelectionItem.setMnemonic('o');
        reformatSelectionItem.setAccelerator(
                KeyStroke.getKeyStroke(KeyEvent.VK_L, ctrlDownMask | InputEvent.ALT_DOWN_MASK)
        );
        reformatSelectionItem.addActionListener(event ->
                this.editorController.reformatSelectionAction(this.getCurrentTextEditor()));
        editMenu.add(reformatSelectionItem);

        JMenu runMenu = new JMenu(this.resourceBundle.getString("run"));
        this.runMenuItem = new JMenuItem(this.resourceBundle.getString("run"));
        this.runMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0));
        this.runMenuItem.addActionListener(event -> this.run());
        runMenu.add(this.runMenuItem);
        this.stopMenuItem = new JMenuItem(this.text("stop", "Stop"));
        this.stopMenuItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_F5, InputEvent.SHIFT_DOWN_MASK));
        this.stopMenuItem.addActionListener(event -> this.controller.stop());
        this.stopMenuItem.setEnabled(false);
        runMenu.add(this.stopMenuItem);

        JMenu toolsMenu = new JMenu(this.resourceBundle.getString("tools"));
        JMenuItem settingsMenuItem = new JMenuItem(this.resourceBundle.getString("settings"));
        settingsMenuItem.addActionListener(event -> {
                    this.settings = this.handler.parseSettingsXml();
                    new SettingsView(
                            this.viewModels.stream().map(ViewModel::getTextEditor).collect(Collectors.toList()),
                            this.settings,
                            this.controller
                    ).show();
                }
        );
        toolsMenu.add(settingsMenuItem);

        JMenu helpMenu = new JMenu(this.resourceBundle.getString("help"));
        JMenuItem aboutMenuItem = new JMenuItem(this.resourceBundle.getString("about"));
        aboutMenuItem.addActionListener(event -> new AboutView(this.frame).show());
        helpMenu.add(aboutMenuItem);

        this.menuBar.add(fileMenu);
        this.menuBar.add(editMenu);
        this.menuBar.add(runMenu);
        this.menuBar.add(toolsMenu);
        this.menuBar.add(helpMenu);
        this.frame.setJMenuBar(this.menuBar);
    }

    private void run() {
        this.controller.run(
                this.getCurrentView(),
                new AbstractButton[]{this.runBtn, this.runMenuItem},
                new AbstractButton[]{this.stopBtn, this.stopMenuItem});
    }

    /**
     * For messages added after the bundle was written.
     */
    private String text(String key, String fallback) {
        return this.resourceBundle.containsKey(key) ? this.resourceBundle.getString(key) : fallback;
    }

    private ViewModel getCurrentView() {
        return this.viewFor(this.tabPane.getSelectedComponent());
    }

    private ViewModel viewFor(Component tab) {
        return this.viewModels.stream()
                .filter(viewModel -> viewModel.getTab() == tab)
                .findFirst()
                .orElseThrow(IllegalStateException::new);
    }

    private TextEditor getCurrentTextEditor() {
        return this.getCurrentView().getTextEditor();
    }

    private void createTab() {
        ViewModel model = new ViewModel(
                new JPanel(), new TextEditor(), new XHTMLPanel(), new StatusBar(), null,
                this.viewModels.isEmpty() ? this.resourceBundle.getString("tab1")
                        : String.format(this.resourceBundle.getString("tab.d"), tabCounter.incrementAndGet())
        );
        this.setupTab(model);
        this.setupTextEditorAppearance(model.getTextEditor());
        this.addTab(model);
    }

    /**
     * Adds the tab before the "+" tab (if present) and selects it.
     */
    private void addTab(ViewModel model) {
        // The "+" tab is added after the first document, so every later tab goes in front of it.
        int index = this.viewModels.isEmpty() ? 0 : this.tabPane.getTabCount() - 1;
        this.viewModels.add(model);
        this.controller.setupTextChangeListener(model);

        boolean wasIgnoring = this.ignoreTabChanges;
        this.ignoreTabChanges = true;
        try {
            this.tabPane.insertTab(model.getTitle(), null, model.getTab(), null, index);
            this.setupClosableTabs(model);
            this.tabPane.setSelectedComponent(model.getTab());
        } finally {
            this.ignoreTabChanges = wasIgnoring;
        }
        model.getTextEditor().requestFocusInWindow();
    }

    private void setupTab(ViewModel model) {
        model.getTab().setLayout(new BorderLayout());
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.PAGE_AXIS));
        panel.add(new JScrollPane(model.getResultView()));
        panel.add(model.getStatusBar());
        DockFrontend frontend = new DockFrontend(this.frame);
        ColorManager colors = frontend.getController().getColors();
        colors.put(Priority.CLIENT, "title.active.left", this.activeTabColor);
        colors.put(Priority.CLIENT, "title.active.right", this.activeTabColor);
        SplitDockStation station = new SplitDockStation();
        frontend.addRoot("root", station);
        DefaultDockable textDock = Utilities.createDockable(model.getTextEditor().getScrollPane(), model.getTitle());
        frontend.addDockable("document", textDock);
        model.getTab().putClientProperty("document.dockable", textDock);
        frontend.setHideable(textDock, false);
        station.drop(textDock, new SplitDockProperty(0, 0, 1, .6));
        DefaultDockable dockable = Utilities.createDockable(panel, this.resourceBundle.getString("results"));
        dockable.setTitleIcon(FontIcon.of(FontAwesomeSolid.GLASSES, 11));
        frontend.addDockable("results", dockable);
        frontend.setHideable(dockable, false);
        station.drop(dockable, new SplitDockProperty(0, .75, 1, .4));
        model.getTab().add(station, BorderLayout.CENTER);
        model.getTab().putClientProperty("dock.frontend", frontend);
    }

    private void openFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setCurrentDirectory(Utilities.validateDefaultDirectory().toFile());
        chooser.setFileFilter(new FileNameExtensionFilter(this.resourceBundle.getString("jsh.file"), "jsh"));
        if (chooser.showOpenDialog(this.frame) == JFileChooser.APPROVE_OPTION) {
            this.openFile(chooser.getSelectedFile().toPath());
        }
    }

    private void openFile(Path file) {
        Path path = file.toAbsolutePath().normalize();
        ViewModel open = this.findByFile(path);
        if (open != null) {
            this.tabPane.setSelectedComponent(open.getTab());
            return;
        }

        String content;
        try {
            content = Files.readString(path).replace("\r\n", "\n");
        } catch (IOException e) {
            JOptionPane.showMessageDialog(this.frame, e.toString(),
                    this.resourceBundle.getString("open.file"), JOptionPane.ERROR_MESSAGE);
            return;
        }

        ViewModel model = new ViewModel(new JPanel(), new TextEditor(), new XHTMLPanel(), new StatusBar(), path, this.titleFor(path, null));
        this.setupTab(model);
        TextEditor textEditor = model.getTextEditor();
        textEditor.setText(content);
        textEditor.setCaretPosition(0);
        textEditor.discardAllEdits(); // otherwise "undo" would empty the newly opened file
        textEditor.setDirty(false);
        this.setupTextEditorAppearance(textEditor);
        this.addTab(model);
    }

    private ViewModel findByFile(Path path) {
        return this.viewModels.stream()
                .filter(viewModel -> viewModel.getBackingFile() != null
                                     && path.equals(viewModel.getBackingFile().toAbsolutePath().normalize()))
                .findFirst()
                .orElse(null);
    }

    /**
     * The file name, or the whole path if another tab already uses that name.
     */
    private String titleFor(Path file, ViewModel owner) {
        String name = file.getFileName().toString();
        boolean taken = this.viewModels.stream()
                .anyMatch(viewModel -> viewModel != owner && name.equals(viewModel.getTitle()));
        return taken ? file.toString() : name;
    }

    private void addTabButton() {
        JPanel addButton = new JPanel();
        addButton.putClientProperty(DnDTabbedPane.ADD_TAB_BUTTON, Boolean.TRUE);
        this.tabPane.addTab(null, FontIcon.of(FontAwesomeSolid.PLUS, 12), addButton);
        this.tabPane.getModel().addChangeListener(this::tabStateChanged);
    }

    private void tabStateChanged(ChangeEvent e) {
        if (this.ignoreTabChanges
            || this.tabPane.isDragging()
            || this.tabPane.getSelectedIndex() != this.tabPane.getTabCount() - 1) {
            return;
        }
        this.createTab();
    }

    private void saveFile() {
        this.save(this.getCurrentView());
    }

    /**
     * Returns false if the document was not saved.
     */
    private boolean save(ViewModel model) {
        Path savedFile = this.editorController.saveFile(model);
        if (savedFile == null) return false;
        this.afterSave(model, savedFile);
        return true;
    }

    private void saveFileAs() {
        ViewModel model = this.getCurrentView();
        Path savedFile = this.editorController.saveFileAs(model);
        if (savedFile != null) this.afterSave(model, savedFile);
    }

    /**
     * Renames the tab in place, which keeps the undo history, caret and results.
     */
    private void afterSave(ViewModel model, Path file) {
        Path path = file.toAbsolutePath().normalize();
        if (!path.equals(model.getBackingFile())) {
            // Another tab showing the overwritten file is now stale; keep it only if it has unsaved edits.
            ViewModel other = this.findByFile(path);
            if (other != null && other != model && !other.getTextEditor().isDirty()) this.removeTab(other);

            model.setBackingFile(path);
            model.setTitle(this.titleFor(path, model));
            this.tabPane.setTitleAt(this.tabPane.indexOfComponent(model.getTab()), model.getTitle());
            this.setupClosableTabs(model);
            ((DefaultDockable) model.getTab().getClientProperty("document.dockable")).setTitleText(model.getTitle());
        }
        this.fileTree.refreshTree();
    }

    private void setupClosableTabs(ViewModel model) {
        int index = this.tabPane.indexOfComponent(model.getTab());
        JPanel pnlTab = new JPanel(new GridBagLayout());
        pnlTab.setOpaque(false);
        JLabel lblTitle = new JLabel(model.getTitle());
        JButton btnClose = new JButton();
        btnClose.setIcon(FontIcon.of(FontAwesomeSolid.TIMES, 12));
        CompoundBorder border = BorderFactory.createCompoundBorder(BorderFactory
                .createEmptyBorder(), BorderFactory.createEmptyBorder(2, 2, 0, 2));
        btnClose.setBorder(border);
        btnClose.setContentAreaFilled(false);
        btnClose.setFocusable(false);
        btnClose.addActionListener(e -> this.closeTab(model));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 1;
        gbc.insets = new Insets(0, 10, 0, 1);

        pnlTab.add(lblTitle, gbc);

        gbc.gridx++;
        gbc.weightx = 0;
        pnlTab.add(btnClose, gbc);

        this.tabPane.setTabComponentAt(index, pnlTab);
    }

    private void setupMiddleMouseListener() {
        this.tabPane.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isMiddleMouseButton(e)) return;
                int index = tabPane.indexAtLocation(e.getX(), e.getY());
                // The last tab is the "+" button.
                if (index >= 0 && index < tabPane.getTabCount() - 1) {
                    closeTab(viewFor(tabPane.getComponentAt(index)));
                }
            }
        });
    }

    private void removeCurrentTab() {
        this.closeTab(this.getCurrentView());
    }

    /**
     * Closes a document at the user's request, offering to save it first. One document always stays open.
     */
    private void closeTab(ViewModel model) {
        if (this.viewModels.size() <= 1) return;
        if (model.getTextEditor().isDirty()) {
            String name = model.getBackingFile() != null ? model.getBackingFile().toString() : model.getTitle();
            int choice = new SavePromptDialog(this.frame, Collections.singletonList(name)).getResult();
            if (choice == JOptionPane.YES_OPTION) {
                if (!this.save(model)) return;
            } else if (choice != JOptionPane.NO_OPTION) {
                return;
            }
        }
        this.removeTab(model);
    }

    private void removeTab(ViewModel model) {
        // Removing a tab can momentarily select "+", which must not open a new document.
        this.ignoreTabChanges = true;
        try {
            this.viewModels.remove(model);
            this.tabPane.remove(model.getTab());
            // Each tab has its own docking frontend, which otherwise stays registered for ever.
            ((DockFrontend) model.getTab().getClientProperty("dock.frontend")).getController().kill();
            if (this.tabPane.getSelectedIndex() == this.tabPane.getTabCount() - 1) {
                this.tabPane.setSelectedIndex(this.tabPane.getTabCount() - 2);
            }
        } finally {
            this.ignoreTabChanges = false;
        }
    }

    private boolean checkUnsaved() {
        List<ViewModel> unsaved = this.viewModels.stream()
                .filter(viewModel -> viewModel.getTextEditor().isDirty())
                .collect(Collectors.toList());
        if (unsaved.isEmpty()) return true;

        List<String> names = unsaved.stream()
                .map(viewModel -> viewModel.getBackingFile() != null
                        ? viewModel.getBackingFile().toString() : viewModel.getTitle())
                .collect(Collectors.toList());
        switch (new SavePromptDialog(this.frame, names).getResult()) {
            case JOptionPane.YES_OPTION:
                for (ViewModel model : unsaved) {
                    this.tabPane.setSelectedComponent(model.getTab()); // show which file is being saved
                    if (!this.save(model)) return false; // cancelled or failed, so don't exit
                }
                return true;
            case JOptionPane.NO_OPTION:
                return true;
            default:
                return false;
        }
    }

    private void exit() {
        if (this.checkUnsaved()) {
            this.controller.close();
            System.exit(0);
        }
    }

    private class WindowClosingListener extends WindowAdapter {
        @Override
        public void windowClosing(WindowEvent e) {
            EspressoPadView.this.exit();
        }
    }

    private class FrontendAdapter extends DockFrontendAdapter {
        private final JButton showFileTree;
        private final DefaultDockable fileTreeDockable;
        private final DockFrontend frontend;

        public FrontendAdapter(DefaultDockable fileTreeDockable, DockFrontend frontend) {
            this.fileTreeDockable = fileTreeDockable;
            this.frontend = frontend;
            this.showFileTree = new JButton(FontIcon.of(FontAwesomeSolid.WINDOW_RESTORE, 15));
            this.showFileTree.setToolTipText(EspressoPadView.this.resourceBundle.getString("restore.default.view"));
            this.showFileTree.addActionListener(this::setupShowFileTree);
        }

        @Override
        public void hidden(DockFrontend dockFrontend, Dockable dockable) {
            if (dockable == this.fileTreeDockable) {
                EspressoPadView.this.toolBar.add(this.showFileTree);
                EspressoPadView.this.toolBar.revalidate();
            }
        }

        @Override
        public void shown(DockFrontend frontend, Dockable dockable) {
            if (dockable == this.fileTreeDockable) {
                SwingUtilities.invokeLater(new Runnable() {
                    @Override
                    public void run() {
                        EspressoPadView.this.toolBar.remove(FrontendAdapter.this.showFileTree);
                        SwingUtilities.updateComponentTreeUI(EspressoPadView.this.toolBar);
                    }
                });
            }
        }

        private void setupShowFileTree(ActionEvent event) {
            if (this.frontend.isHidden(this.fileTreeDockable)) {
                this.frontend.show(this.fileTreeDockable);
            }
        }
    }
}
