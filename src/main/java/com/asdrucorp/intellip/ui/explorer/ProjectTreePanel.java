package com.asdrucorp.intellip.ui.explorer;

import com.asdrucorp.intellip.presenter.ProjectTreeView;
import com.asdrucorp.intellip.project.FileEntry;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.icons.FlatTreeClosedIcon;
import com.formdev.flatlaf.icons.FlatTreeLeafIcon;
import com.formdev.flatlaf.icons.FlatTreeOpenIcon;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DropMode;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JToolBar;
import javax.swing.JTree;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.TransferHandler;
import javax.swing.UIManager;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeWillExpandListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * The project tree sidebar, like VS Code's explorer. Passive: it shows the folders the presenter pushes, and reports
 * clicks, keys, drags and drops. File operations, validation and watching the disk are the presenter's.
 */
@Component
@Lazy
public class ProjectTreePanel extends JPanel implements ProjectTreeView {

    private static final String EMPTY_CARD = "empty";
    private static final String TREE_CARD = "tree";

    private enum Kind { ROOT, ENTRY, PLACEHOLDER, LOADING }

    /** A row of the tree. {@code toString} is the label. */
    private static final class FileNode extends DefaultMutableTreeNode {
        final Path path;
        final String name;
        final boolean directory;
        final Kind kind;

        FileNode(Path path, String name, boolean directory, Kind kind) {
            super(null, directory);
            this.path = path;
            this.name = name;
            this.directory = directory;
            this.kind = kind;
        }

        static FileNode loading() {
            return new FileNode(null, "Loading…", false, Kind.LOADING);
        }

        boolean hasLoadingChild() {
            return getChildCount() > 0 && ((FileNode) getChildAt(0)).kind == Kind.LOADING;
        }

        @Override
        public String toString() {
            return name;
        }
    }

    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards);
    private final DefaultTreeModel model = new DefaultTreeModel(null, true);
    private final JTree tree = new JTree(model);
    private final InlineNameEditor nameEditor = new InlineNameEditor(tree);
    private final Map<Path, FileNode> nodes = new HashMap<>();
    private final String revealLabel;

    private Listener listener;
    private boolean silentExpand;
    /** Paths being dragged from this tree, so a drop knows it is a move and not an external copy. */
    private List<Path> dragging;

    public ProjectTreePanel() {
        super(new BorderLayout());
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        revealLabel = os.contains("win") ? "Reveal in File Explorer" : os.contains("mac") ? "Reveal in Finder" : "Open Containing Folder";

        add(createHeader(), BorderLayout.NORTH);
        body.add(createEmptyState(), EMPTY_CARD);
        JScrollPane scroll = new JScrollPane(tree);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        body.add(scroll, TREE_CARD);
        add(body, BorderLayout.CENTER);
        configureTree();
        setPreferredSize(new java.awt.Dimension(260, 400));
        cards.show(body, EMPTY_CARD);
    }

    private JComponent createHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 4));
        JLabel title = new JLabel("Project");
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        header.add(title, BorderLayout.WEST);

        JToolBar toolbar = new JToolBar();
        toolbar.setFloatable(false);
        toolbar.setOpaque(false);
        toolbar.setBorder(BorderFactory.createEmptyBorder());
        toolbar.add(toolButton(ExplorerIcons.newFile(), "New File…", () -> fire(l -> l.onNewFileRequested(selectedTarget()))));
        toolbar.add(toolButton(ExplorerIcons.newFolder(), "New Folder…", () -> fire(l -> l.onNewFolderRequested(selectedTarget()))));
        toolbar.add(toolButton(ExplorerIcons.refresh(), "Refresh from Disk", () -> fire(Listener::onRefreshRequested)));
        toolbar.add(toolButton(ExplorerIcons.collapseAll(), "Collapse All", this::collapseAll));
        header.add(toolbar, BorderLayout.EAST);
        return header;
    }

    private JButton toolButton(Icon icon, String tooltip, Runnable action) {
        JButton button = new JButton(icon);
        button.setToolTipText(tooltip);
        button.setFocusable(false);
        button.putClientProperty(FlatClientProperties.BUTTON_TYPE, FlatClientProperties.BUTTON_TYPE_TOOLBAR_BUTTON);
        button.addActionListener(_ -> action.run());
        return button;
    }

    private JComponent createEmptyState() {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBorder(BorderFactory.createEmptyBorder(24, 16, 16, 16));
        JLabel text = new JLabel("<html><div style='text-align:center'>You have not yet opened a folder.</div></html>");
        text.setHorizontalAlignment(SwingConstants.CENTER);
        text.setForeground(UIManager.getColor("Label.disabledForeground"));
        text.setAlignmentX(CENTER_ALIGNMENT);
        JButton open = new JButton("Open Folder…");
        open.setAlignmentX(CENTER_ALIGNMENT);
        open.addActionListener(_ -> fire(Listener::onOpenFolderRequested));
        panel.add(text);
        panel.add(Box.createVerticalStrut(12));
        panel.add(open);
        panel.add(Box.createVerticalGlue());
        return panel;
    }

    private void configureTree() {
        tree.setRootVisible(true);
        tree.setShowsRootHandles(true);
        tree.setToggleClickCount(1);
        tree.setEditable(false);
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.DISCONTIGUOUS_TREE_SELECTION);
        tree.setCellRenderer(new Renderer());
        tree.setDragEnabled(true);
        tree.setDropMode(DropMode.ON);
        tree.setTransferHandler(new FilesTransferHandler());
        ToolTipManager.sharedInstance().registerComponent(tree);

        tree.addTreeWillExpandListener(new TreeWillExpandListener() {
            @Override
            public void treeWillExpand(TreeExpansionEvent event) {
                FileNode node = (FileNode) event.getPath().getLastPathComponent();
                if (!silentExpand && node.hasLoadingChild()) {
                    fire(l -> l.onExpanded(node.path));
                }
            }

            @Override
            public void treeWillCollapse(TreeExpansionEvent event) {
            }
        });

        bind(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "intellip.open", this::openSelection);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "intellip.rename", this::renameSelection);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "intellip.delete", this::deleteSelection);
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                "intellip.copyPath", () -> fire(l -> l.onCopyPathRequested(selectedPaths(), false)));
        bind(KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                "intellip.copyRelativePath", () -> fire(l -> l.onCopyPathRequested(selectedPaths(), true)));

        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                maybeShowMenu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                maybeShowMenu(e);
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e) || e.getClickCount() != 1
                        || (e.getModifiersEx() & (InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK)) != 0) {
                    return;
                }
                FileNode node = nodeAt(e.getY());
                if (node != null && node.kind == Kind.ENTRY && !node.directory) {
                    fire(l -> l.onOpenRequested(node.path));
                }
            }
        });
    }

    private void bind(KeyStroke key, String name, Runnable action) {
        tree.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
        tree.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    // --- ProjectTreeView ---

    @Override
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override
    public void showEmpty() {
        nameEditor.cancel();
        nodes.clear();
        model.setRoot(null);
        cards.show(body, EMPTY_CARD);
    }

    @Override
    public void setRoot(Path root, String name) {
        nameEditor.cancel();
        nodes.clear();
        FileNode node = new FileNode(root, name, true, Kind.ROOT);
        node.add(FileNode.loading());
        nodes.put(root, node);
        model.setRoot(node);
        expandSilently(new TreePath(node));
        cards.show(body, TREE_CARD);
    }

    @Override
    public void setChildren(Path directory, List<FileEntry> children) {
        FileNode parent = nodes.get(directory);
        if (parent == null || !parent.directory) {
            return;
        }
        TreePath parentPath = new TreePath(parent.getPath());
        boolean expanded = tree.isExpanded(parentPath);

        Map<Path, FileEntry> wanted = new HashMap<>();
        for (FileEntry entry : children) {
            wanted.put(entry.path(), entry);
        }
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            FileNode child = (FileNode) parent.getChildAt(i);
            if (child.kind == Kind.LOADING) {
                model.removeNodeFromParent(child);
            } else if (child.kind == Kind.ENTRY) {
                FileEntry entry = wanted.get(child.path);
                if (entry == null || entry.directory() != child.directory || !entry.name().equals(child.name)) {
                    forget(child);
                    model.removeNodeFromParent(child);
                }
            }
        }
        int offset = parent.getChildCount() > 0 && ((FileNode) parent.getChildAt(0)).kind == Kind.PLACEHOLDER ? 1 : 0;
        for (int i = 0; i < children.size(); i++) {
            FileEntry entry = children.get(i);
            int index = i + offset;
            FileNode existing = nodes.get(entry.path());
            if (existing != null && existing.getParent() == parent) {
                if (parent.getIndex(existing) != index) {
                    model.removeNodeFromParent(existing);
                    model.insertNodeInto(existing, parent, index);
                }
                continue;
            }
            FileNode node = new FileNode(entry.path(), entry.name(), entry.directory(), Kind.ENTRY);
            if (entry.directory()) {
                node.add(FileNode.loading());
            }
            nodes.put(entry.path(), node);
            model.insertNodeInto(node, parent, index);
        }
        if (expanded && !tree.isExpanded(parentPath)) {
            expandSilently(parentPath);
        }
    }

    @Override
    public void startCreate(Path parent, boolean folder) {
        FileNode parentNode = nodes.get(parent);
        if (parentNode == null) {
            return;
        }
        nameEditor.cancel();
        expandSilently(new TreePath(parentNode.getPath()));
        FileNode placeholder = new FileNode(null, "", folder, Kind.PLACEHOLDER);
        model.insertNodeInto(placeholder, parentNode, 0);
        TreePath row = new TreePath(placeholder.getPath());
        tree.setSelectionPath(row);
        scrollToRow(row);
        Runnable remove = () -> {
            if (placeholder.getParent() != null) {
                model.removeNodeFromParent(placeholder);
            }
        };
        nameEditor.begin(row, "", 0,
                name -> listener.validateNewName(parent, name),
                name -> {
                    remove.run();
                    listener.onCreateCommitted(parent, name, folder);
                },
                remove);
    }

    @Override
    public void startRename(Path path) {
        FileNode node = nodes.get(path);
        if (node == null || node.kind != Kind.ENTRY) {
            return;
        }
        TreePath row = new TreePath(node.getPath());
        tree.setSelectionPath(row);
        scrollToRow(row);
        int dot = node.directory ? -1 : node.name.lastIndexOf('.');
        nameEditor.begin(row, node.name, dot > 0 ? dot : node.name.length(),
                name -> listener.validateRename(path, name),
                name -> {
                    if (!name.equals(node.name)) {
                        listener.onRenameCommitted(path, name);
                    }
                },
                () -> { });
    }

    @Override
    public void reveal(Path path) {
        FileNode node = nodes.get(path);
        if (node == null || nameEditor.isActive()) {
            return;
        }
        TreePath row = new TreePath(node.getPath());
        if (row.getParentPath() != null) {
            tree.expandPath(row.getParentPath());
        }
        tree.setSelectionPath(row);
        scrollToRow(row);
    }

    @Override
    public boolean confirm(String title, String message, String confirmLabel) {
        Object[] options = {confirmLabel, "Cancel"};
        return JOptionPane.showOptionDialog(SwingUtilities.getWindowAncestor(this), message, title,
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]) == 0;
    }

    @Override
    public void showError(String message) {
        JOptionPane.showMessageDialog(SwingUtilities.getWindowAncestor(this), message, "intelliP", JOptionPane.ERROR_MESSAGE);
    }

    @Override
    public void copyToClipboard(String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    // --- gestures ---

    private void fire(Consumer<Listener> event) {
        if (listener != null) {
            event.accept(listener);
        }
    }

    private void openSelection() {
        TreePath lead = tree.getLeadSelectionPath();
        if (lead == null) {
            return;
        }
        FileNode node = (FileNode) lead.getLastPathComponent();
        if (node.kind == Kind.ENTRY && !node.directory) {
            fire(l -> l.onOpenRequested(node.path));
        } else if (tree.isExpanded(lead)) {
            tree.collapsePath(lead);
        } else {
            tree.expandPath(lead);
        }
    }

    private void renameSelection() {
        TreePath lead = tree.getLeadSelectionPath();
        if (lead != null && ((FileNode) lead.getLastPathComponent()).kind == Kind.ENTRY) {
            fire(l -> l.onRenameRequested(((FileNode) lead.getLastPathComponent()).path));
        }
    }

    private void deleteSelection() {
        List<Path> selected = selectedPaths();
        if (!selected.isEmpty()) {
            fire(l -> l.onDeleteRequested(selected));
        }
    }

    private void collapseAll() {
        for (int row = tree.getRowCount() - 1; row > 0; row--) {
            tree.collapseRow(row);
        }
    }

    private void maybeShowMenu(MouseEvent e) {
        if (!e.isPopupTrigger() || model.getRoot() == null) {
            return;
        }
        FileNode node = nodeAt(e.getY());
        if (node == null) {
            tree.clearSelection();
        } else {
            TreePath row = new TreePath(node.getPath());
            if (!tree.isPathSelected(row)) {
                tree.setSelectionPath(row);
            }
        }
        createMenu(node).show(tree, e.getX(), e.getY());
    }

    private JPopupMenu createMenu(FileNode clicked) {
        JPopupMenu menu = new JPopupMenu();
        List<Path> selected = selectedPaths();
        Path target = clicked == null ? null : clicked.path;
        boolean entry = clicked != null && clicked.kind == Kind.ENTRY;

        menu.add(item("New File…", null, () -> fire(l -> l.onNewFileRequested(target))));
        menu.add(item("New Folder…", null, () -> fire(l -> l.onNewFolderRequested(target))));
        menu.addSeparator();
        if (entry && selected.size() <= 1) {
            menu.add(item("Rename…", KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), () -> fire(l -> l.onRenameRequested(target))));
        }
        if (entry) {
            menu.add(item("Delete", KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), this::deleteSelection));
            menu.addSeparator();
        }
        menu.add(item("Copy Path", KeyStroke.getKeyStroke(KeyEvent.VK_C, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                () -> fire(l -> l.onCopyPathRequested(selected, false))));
        menu.add(item("Copy Relative Path", KeyStroke.getKeyStroke(KeyEvent.VK_C,
                        InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK),
                () -> fire(l -> l.onCopyPathRequested(selected, true))));
        menu.addSeparator();
        menu.add(item(revealLabel, null, () -> fire(l -> l.onRevealRequested(target))));
        menu.add(item("Refresh from Disk", null, () -> fire(Listener::onRefreshRequested)));
        return menu;
    }

    private static JMenuItem item(String text, KeyStroke accelerator, Runnable action) {
        JMenuItem item = new JMenuItem(text);
        item.setAccelerator(accelerator);
        item.addActionListener(_ -> action.run());
        return item;
    }

    // --- helpers ---

    /** Selected files and folders, without the root. */
    private List<Path> selectedPaths() {
        List<Path> paths = new ArrayList<>();
        TreePath[] selection = tree.getSelectionPaths();
        if (selection != null) {
            for (TreePath row : selection) {
                FileNode node = (FileNode) row.getLastPathComponent();
                if (node.kind == Kind.ENTRY) {
                    paths.add(node.path);
                }
            }
        }
        return paths;
    }

    /** The selected file or folder that "New File" should go next to, or {@code null} for the root. */
    private Path selectedTarget() {
        TreePath lead = tree.getLeadSelectionPath();
        if (lead == null) {
            return null;
        }
        FileNode node = (FileNode) lead.getLastPathComponent();
        return node.kind == Kind.ENTRY ? node.path : null;
    }

    /** The row under {@code y}, across the full width (FlatLaf paints wide selection). */
    private FileNode nodeAt(int y) {
        int row = tree.getClosestRowForLocation(0, y);
        Rectangle bounds = row < 0 ? null : tree.getRowBounds(row);
        if (bounds == null || y < bounds.y || y >= bounds.y + bounds.height) {
            return null;
        }
        return (FileNode) tree.getPathForRow(row).getLastPathComponent();
    }

    private void expandSilently(TreePath path) {
        silentExpand = true;
        try {
            tree.expandPath(path);
        } finally {
            silentExpand = false;
        }
    }

    private void scrollToRow(TreePath row) {
        Rectangle bounds = tree.getPathBounds(row);
        if (bounds != null) {
            tree.scrollRectToVisible(new Rectangle(0, bounds.y, 1, bounds.height));
        }
    }

    /** Drops {@code node} and everything below it from the path index. */
    private void forget(FileNode node) {
        if (node.path != null && nodes.get(node.path) == node) {
            nodes.remove(node.path);
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            forget((FileNode) node.getChildAt(i));
        }
    }

    /**
     * Labels rows with names; the root in bold, placeholders blank. FlatLaf hides the default tree icons, so the
     * folder and file icons are set here.
     */
    private static final class Renderer extends DefaultTreeCellRenderer {
        private final Icon folder = new FlatTreeClosedIcon();
        private final Icon openFolder = new FlatTreeOpenIcon();
        private final Icon file = new FlatTreeLeafIcon();

        @Override
        public java.awt.Component getTreeCellRendererComponent(JTree tree, Object value, boolean selected, boolean expanded,
                                                               boolean leaf, int row, boolean hasFocus) {
            super.getTreeCellRendererComponent(tree, value, selected, expanded, leaf, row, hasFocus);
            FileNode node = (FileNode) value;
            setFont(node.kind == Kind.ROOT ? tree.getFont().deriveFont(Font.BOLD) : tree.getFont());
            setToolTipText(node.path == null ? null : node.path.toString());
            switch (node.kind) {
                case LOADING -> {
                    setIcon(null);
                    setForeground(UIManager.getColor("Label.disabledForeground"));
                }
                case PLACEHOLDER -> {
                    // A space keeps the row as tall as the others; the inline name field covers it.
                    setText(" ");
                    setIcon(node.directory ? folder : file);
                }
                case ROOT, ENTRY -> setIcon(node.directory ? (expanded ? openFolder : folder) : file);
            }
            return this;
        }
    }

    /** Drags entries out as files (into Explorer too), moves them on drop inside the tree, copies files dropped from outside. */
    private final class FilesTransferHandler extends TransferHandler {

        @Override
        public int getSourceActions(JComponent c) {
            return COPY_OR_MOVE;
        }

        @Override
        protected Transferable createTransferable(JComponent c) {
            List<Path> selected = selectedPaths();
            if (selected.isEmpty() || nameEditor.isActive()) {
                return null;
            }
            dragging = selected;
            List<File> files = selected.stream().map(Path::toFile).toList();
            return new Transferable() {
                @Override
                public DataFlavor[] getTransferDataFlavors() {
                    return new DataFlavor[]{DataFlavor.javaFileListFlavor};
                }

                @Override
                public boolean isDataFlavorSupported(DataFlavor flavor) {
                    return DataFlavor.javaFileListFlavor.equals(flavor);
                }

                @Override
                public Object getTransferData(DataFlavor flavor) {
                    return files;
                }
            };
        }

        @Override
        protected void exportDone(JComponent source, Transferable data, int action) {
            dragging = null;
        }

        @Override
        public boolean canImport(TransferSupport support) {
            if (!support.isDrop() || !support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                return false;
            }
            Path target = dropTarget(support);
            if (target == null) {
                return false;
            }
            List<Path> sources = dragging;
            if (sources != null) {
                for (Path source : sources) {
                    if (target.startsWith(source)) {
                        return false;
                    }
                }
                boolean copy = support.getDropAction() == COPY;
                return copy || !sources.stream().allMatch(source -> target.equals(source.getParent()));
            }
            return true;
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) {
                return false;
            }
            Path target = dropTarget(support);
            List<Path> sources;
            try {
                @SuppressWarnings("unchecked")
                List<File> files = (List<File>) support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                sources = files.stream().map(File::toPath).toList();
            } catch (Exception e) {
                return false;
            }
            boolean move = dragging != null && support.getDropAction() == MOVE;
            // Let the drag finish before the presenter shows a confirmation dialog.
            SwingUtilities.invokeLater(() -> fire(move
                    ? l -> l.onMoveRequested(sources, target)
                    : l -> l.onCopyRequested(sources, target)));
            return true;
        }

        /** The folder a drop goes into: the folder under the pointer, or the folder of the file under it. */
        private Path dropTarget(TransferSupport support) {
            JTree.DropLocation location = (JTree.DropLocation) support.getDropLocation();
            TreePath row = location.getPath();
            FileNode node = (FileNode) (row == null ? model.getRoot() : row.getLastPathComponent());
            while (node != null && (node.kind == Kind.PLACEHOLDER || node.kind == Kind.LOADING || !node.directory)) {
                node = (FileNode) node.getParent();
            }
            return node == null ? null : node.path;
        }
    }
}
