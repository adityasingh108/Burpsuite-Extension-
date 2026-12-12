package dev.burpscope;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeCellRenderer;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class TargetsPanel extends JPanel {
    private static final List<ManualTargets.Entry> EXAMPLES = ManualTargets.parse("""
            https://api.example.test 28
            http://api.example.test 3
            https://docs.example.test 14
            https://portal.example.test 42
            https://portal.example.test:8443 6
            https://static.example.test 19
            """);

    private final JComboBox<String> source = new JComboBox<>(new String[]{"Examples", "My targets"});
    private final JTextField search = new JTextField(18);
    private final JComboBox<String> protocol = new JComboBox<>(new String[]{"All protocols", "HTTPS", "HTTP"});
    private final JComboBox<String> theme = new JComboBox<>(new String[]{"Burp", "Light", "Dark"});
    private final JTree tree = new JTree(new DefaultMutableTreeNode());
    private final DefaultTreeCellRenderer renderer = new DefaultTreeCellRenderer();
    private final JTextArea totals = caption("");
    private final JTextArea details = new JTextArea(5, 30);
    private final JTextArea editor = new JTextArea(7, 32);
    private final JTextArea message = caption("Lists and counts are local to this session.");
    private List<ManualTargets.Entry> entries = List.of();
    private boolean resettingFilters;

    TargetsPanel() {
        super(new BorderLayout(12, 12));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        JPanel toolbar = new JPanel(new BorderLayout(12, 0));
        toolbar.add(source, BorderLayout.WEST);
        source.getAccessibleContext().setAccessibleName("Target list");
        toolbar.add(labeled("Search", search), BorderLayout.CENTER);
        JPanel options = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        protocol.getAccessibleContext().setAccessibleName("Protocol filter");
        options.add(protocol);
        options.add(labeled("Theme", theme));
        toolbar.add(options, BorderLayout.EAST);
        add(toolbar, BorderLayout.NORTH);

        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setRowHeight(Math.max(28, tree.getFontMetrics(tree.getFont()).getHeight() + 8));
        tree.getAccessibleContext().setAccessibleName("Hosts and origins");
        tree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        renderer.setLeafIcon(null);
        renderer.setOpenIcon(null);
        renderer.setClosedIcon(null);
        tree.setCellRenderer(renderer);
        tree.addTreeSelectionListener(event -> showSelection());
        JPanel directory = new JPanel(new BorderLayout(0, 8));
        directory.add(new JScrollPane(tree), BorderLayout.CENTER);
        directory.add(totals, BorderLayout.SOUTH);
        directory.setPreferredSize(new Dimension(350, 420));
        directory.setMinimumSize(new Dimension(160, 160));

        JPanel side = detailsAndEditor();
        side.setMinimumSize(new Dimension(300, 220));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, directory, side);
        split.setBorder(null);
        split.setResizeWeight(0.35);
        split.setContinuousLayout(true);
        add(split, BorderLayout.CENTER);
        source.addActionListener(event -> resetFilters());
        protocol.addActionListener(event -> rebuildTree());
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { rebuildTree(); }
            @Override public void removeUpdate(DocumentEvent event) { rebuildTree(); }
            @Override public void changedUpdate(DocumentEvent event) { rebuildTree(); }
        });
        theme.addActionListener(event -> applyTheme());
        rebuildTree();
    }

    private JPanel detailsAndEditor() {
        JPanel side = new JPanel(new BorderLayout(0, 18));
        side.setBorder(BorderFactory.createEmptyBorder(4, 12, 0, 0));
        details.setEditable(false);
        details.setLineWrap(true);
        details.setMargin(new java.awt.Insets(10, 12, 10, 12));
        JPanel selection = new JPanel(new BorderLayout(0, 8));
        selection.add(heading("Selected target", details), BorderLayout.NORTH);
        selection.add(new JScrollPane(details), BorderLayout.CENTER);
        side.add(selection, BorderLayout.NORTH);

        JPanel input = new JPanel(new BorderLayout(0, 8));
        JPanel labels = new JPanel(new BorderLayout(0, 4));
        labels.add(heading("My targets", editor), BorderLayout.NORTH);
        labels.add(caption("One host or origin per line. Optional count, e.g. api.example.test 28"),
                BorderLayout.CENTER);
        editor.setFont(new Font(Font.MONOSPACED, Font.PLAIN, editor.getFont().getSize()));
        editor.setMargin(new java.awt.Insets(10, 12, 10, 12));
        input.add(labels, BorderLayout.NORTH);
        input.add(new JScrollPane(editor), BorderLayout.CENTER);
        JButton refresh = new JButton("Refresh list");
        refresh.addActionListener(event -> refreshList());
        JButton revert = new JButton("Revert edits");
        revert.addActionListener(event -> {
            editor.setText(ManualTargets.format(entries));
            message.setText("Restored the last applied list.");
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEADING, 6, 0));
        buttons.add(refresh);
        buttons.add(revert);
        JPanel footer = new JPanel(new BorderLayout(0, 6));
        footer.add(buttons, BorderLayout.NORTH);
        footer.add(message, BorderLayout.SOUTH);
        input.add(footer, BorderLayout.SOUTH);
        side.add(input, BorderLayout.CENTER);
        return side;
    }

    private static JPanel labeled(String title, JComponent field) {
        JPanel group = new JPanel(new BorderLayout(8, 0));
        JLabel label = new JLabel(title);
        label.setLabelFor(field);
        group.add(label, BorderLayout.WEST);
        group.add(field, BorderLayout.CENTER);
        return group;
    }

    private static JLabel heading(String title, JComponent field) {
        JLabel heading = new JLabel(title);
        heading.setLabelFor(field);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD, 16f));
        return heading;
    }

    private static JTextArea caption(String text) {
        JTextArea label = new JTextArea(text);
        label.setEditable(false);
        label.setFocusable(false);
        label.setLineWrap(true);
        label.setWrapStyleWord(true);
        label.setFont(UIManager.getFont("Label.font"));
        label.setOpaque(false);
        label.setBorder(null);
        return label;
    }

    private void refreshList() {
        try {
            entries = ManualTargets.parse(editor.getText());
        } catch (IllegalArgumentException error) {
            message.setText(error.getMessage());
            editor.requestFocusInWindow();
            return;
        }
        if (source.getSelectedIndex() == 0) {
            source.setSelectedIndex(1);
        } else {
            rebuildTree();
        }
        message.setText(entries.isEmpty() ? "Manual list cleared." : "Applied " + quantity(entries.size(), "origin") + ".");
    }

    private void resetFilters() {
        resettingFilters = true;
        try {
            search.setText("");
            protocol.setSelectedIndex(0);
        } finally {
            resettingFilters = false;
        }
        rebuildTree();
    }

    private static String quantity(long count, String noun) {
        return count + " " + noun + (count == 1 ? "" : "s");
    }

    private record Item(String key, List<ManualTargets.Entry> origins, long requests) {
        @Override public String toString() {
            return key + "    (" + requests + ")";
        }
    }

    private Item selectedItem() {
        if (tree.getLastSelectedPathComponent() instanceof DefaultMutableTreeNode node
                && node.getUserObject() instanceof Item item) {
            return item;
        }
        return null;
    }

    private void rebuildTree() {
        if (resettingFilters) {
            return;
        }
        Item previous = selectedItem();
        Set<String> expanded = expandedHosts();
        String query = search.getText().strip().toLowerCase(Locale.ROOT);
        String scheme = protocol.getSelectedItem().toString().toLowerCase(Locale.ROOT);
        List<ManualTargets.Entry> list = source.getSelectedIndex() == 0 ? EXAMPLES : entries;
        Map<String, List<ManualTargets.Entry>> hosts = new TreeMap<>();
        for (ManualTargets.Entry entry : list) {
            URI uri = URI.create(entry.origin());
            if (protocol.getSelectedIndex() != 0 && !uri.getScheme().equals(scheme)) {
                continue;
            }
            if (entry.origin().contains(query)) {
                hosts.computeIfAbsent(uri.getHost(), ignored -> new ArrayList<>()).add(entry);
            }
        }

        DefaultMutableTreeNode root = new DefaultMutableTreeNode();
        DefaultMutableTreeNode selected = null;
        long total = 0;
        for (var group : hosts.entrySet()) {
            long requests = group.getValue().stream().mapToLong(ManualTargets.Entry::requests).sum();
            total += requests;
            Item host = new Item(group.getKey(), group.getValue(), requests);
            DefaultMutableTreeNode parent = new DefaultMutableTreeNode(host);
            root.add(parent);
            if (previous != null && host.key().equals(previous.key())) {
                selected = parent;
            }
            for (ManualTargets.Entry entry : group.getValue()) {
                Item origin = new Item(entry.origin(), List.of(entry), entry.requests());
                DefaultMutableTreeNode child = new DefaultMutableTreeNode(origin);
                parent.add(child);
                if (previous != null && origin.key().equals(previous.key())) {
                    selected = child;
                }
            }
        }
        tree.setModel(new DefaultTreeModel(root));
        totals.setText(quantity(hosts.size(), "host") + "   ·   " + quantity(total, "request"));
        if (hosts.isEmpty()) {
            details.setText(list.isEmpty() ? "Enter targets below and choose Refresh list." : "No matching targets.");
            return;
        }
        for (int index = 0; index < root.getChildCount(); index++) {
            DefaultMutableTreeNode node = (DefaultMutableTreeNode) root.getChildAt(index);
            Item host = (Item) node.getUserObject();
            if (expanded.contains(host.key())) {
                tree.expandPath(new TreePath(node.getPath()));
            }
        }
        if (selected == null) {
            selected = (DefaultMutableTreeNode) root.getFirstChild();
            tree.expandPath(new TreePath(selected.getPath()));
        }
        TreePath path = new TreePath(selected.getPath());
        tree.setSelectionPath(path);
        tree.scrollPathToVisible(path);
    }

    private Set<String> expandedHosts() {
        Set<String> hosts = new HashSet<>();
        for (int row = 0; row < tree.getRowCount(); row++) {
            if (tree.isExpanded(row)) {
                var node = (DefaultMutableTreeNode) tree.getPathForRow(row).getLastPathComponent();
                hosts.add(((Item) node.getUserObject()).key());
            }
        }
        return hosts;
    }

    private void showSelection() {
        Item selected = selectedItem();
        if (selected == null) {
            details.setText("");
            return;
        }
        StringBuilder text = new StringBuilder(selected.key());
        text.append("\n").append(quantity(selected.requests(), "request"));
        text.append(source.getSelectedIndex() == 0 ? " (example)" : " (manual)");
        for (var entry : selected.origins()) {
            URI uri = URI.create(entry.origin());
            int port = uri.getPort();
            if (port == -1) {
                port = uri.getScheme().equals("https") ? 443 : 80;
            }
            text.append("\n").append(uri.getScheme().toUpperCase(Locale.ROOT))
                    .append("   ·   Port ").append(port).append("   ·   ").append(quantity(entry.requests(), "request"));
        }
        details.setText(text.toString());
        details.setCaretPosition(0);
    }

    private void applyTheme() {
        boolean followBurp = theme.getSelectedIndex() == 0;
        boolean dark = theme.getSelectedIndex() == 2;
        Color surface = followBurp ? UIManager.getColor("Panel.background")
                : dark ? new Color(0x202630) : new Color(0xF2F5F9);
        Color ink = followBurp ? UIManager.getColor("Label.foreground")
                : dark ? new Color(0xEDF1F7) : new Color(0x192635);
        Color field = followBurp ? UIManager.getColor("TextArea.background")
                : dark ? new Color(0x151A22) : Color.WHITE;
        stylePanels(this, surface, ink);
        tree.setBackground(field);
        tree.setForeground(ink);
        renderer.setBackgroundNonSelectionColor(field);
        renderer.setTextNonSelectionColor(ink);
        renderer.setBackgroundSelectionColor(followBurp ? UIManager.getColor("Tree.selectionBackground")
                : new Color(0x235DB8));
        renderer.setTextSelectionColor(followBurp ? UIManager.getColor("Tree.selectionForeground") : Color.WHITE);
        for (var text : List.of(editor, details, search)) {
            text.setBackground(field);
            text.setForeground(ink);
            text.setCaretColor(ink);
        }
        repaint();
    }

    private static void stylePanels(Container parent, Color surface, Color ink) {
        parent.setBackground(surface);
        for (Component child : parent.getComponents()) {
            if (child instanceof JPanel || child instanceof JSplitPane) {
                stylePanels((Container) child, surface, ink);
            } else if (child instanceof JLabel || child instanceof JTextArea) {
                child.setForeground(ink);
            }
        }
    }
}
