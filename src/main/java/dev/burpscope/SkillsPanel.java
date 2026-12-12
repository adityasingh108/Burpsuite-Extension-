package dev.burpscope;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Insets;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;

final class SkillsPanel extends JPanel {
    private final DefaultListModel<SkillDocument> library = new DefaultListModel<>();
    private final JList<SkillDocument> files = new JList<>(library);
    private final JButton add = new JButton("Import skill…");
    private final JButton remove = new JButton("Remove from list");
    private final JLabel count = new JLabel("0 files");
    private final JLabel path = new JLabel("Preview");
    private final JTextArea preview = new JTextArea();
    private final JLabel status = new JLabel("Import Markdown, JSON or a folder containing SKILL.md.");
    private SwingWorker<List<SkillDocument>, Void> worker;
    private boolean closed;

    SkillsPanel() {
        super(new BorderLayout(0, 10));
        setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 12));
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING, 8, 0));
        add.addActionListener(event -> chooseFiles());
        remove.addActionListener(event -> removeSelected());
        remove.setEnabled(false);
        toolbar.add(add);
        toolbar.add(remove);
        toolbar.add(count);
        add(toolbar, BorderLayout.NORTH);

        files.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        files.getAccessibleContext().setAccessibleName("Imported skills");
        DefaultListCellRenderer renderer = new DefaultListCellRenderer();
        renderer.putClientProperty("html.disable", Boolean.TRUE);
        files.setCellRenderer(renderer);
        files.setFixedCellHeight(Math.max(30, files.getFontMetrics(files.getFont()).getHeight() + 8));
        files.addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                showSelected();
            }
        });
        JScrollPane sidebar = new JScrollPane(files);
        sidebar.setPreferredSize(new Dimension(290, 360));

        path.putClientProperty("html.disable", Boolean.TRUE);
        path.setLabelFor(preview);
        preview.setEditable(false);
        preview.setFont(new Font(Font.MONOSPACED, Font.PLAIN, preview.getFont().getSize()));
        preview.setMargin(new Insets(10, 12, 10, 12));
        preview.setTabSize(4);
        JPanel viewer = new JPanel(new BorderLayout(0, 8));
        viewer.setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 0));
        viewer.add(path, BorderLayout.NORTH);
        viewer.add(new JScrollPane(preview), BorderLayout.CENTER);
        viewer.add(new JLabel("Read-only preview  ·  Stored in memory until extension unload"), BorderLayout.SOUTH);

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, sidebar, viewer);
        split.setResizeWeight(0.2);
        split.setContinuousLayout(true);
        split.setBorder(null);
        add(split, BorderLayout.CENTER);
        status.putClientProperty("html.disable", Boolean.TRUE);
        add(status, BorderLayout.SOUTH);
    }

    private void chooseFiles() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Import skill files or folders");
        chooser.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
        chooser.setMultiSelectionEnabled(true);
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter("Markdown and JSON", "md", "markdown", "json"));
        if (chooser.showDialog(this, "Import") != JFileChooser.APPROVE_OPTION || closed) {
            return;
        }
        List<Path> selection = Arrays.stream(chooser.getSelectedFiles()).map(File::toPath).toList();
        if (selection.isEmpty() || selection.size() > SkillDocument.MAX_FILES) {
            status.setText("Select between 1 and " + SkillDocument.MAX_FILES + " files or folders.");
            return;
        }
        List<SkillDocument> current = Collections.list(library.elements());
        add.setEnabled(false);
        remove.setEnabled(false);
        status.setText("Reading files…");
        worker = new SwingWorker<>() {
            @Override
            protected List<SkillDocument> doInBackground() throws IOException {
                return SkillDocument.importFiles(current, selection);
            }

            @Override
            protected void done() {
                if (closed || isCancelled()) {
                    return;
                }
                try {
                    List<SkillDocument> updated = get();
                    library.clear();
                    library.addAll(updated);
                    files.setSelectedIndex(library.size() - 1);
                    files.ensureIndexIsVisible(files.getSelectedIndex());
                    status.setText("Import complete.");
                } catch (ExecutionException error) {
                    Throwable cause = error.getCause();
                    status.setText(cause instanceof IOException ? cause.getMessage() : "Unable to import the selection.");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    status.setText("Import interrupted.");
                } finally {
                    worker = null;
                    add.setEnabled(true);
                    remove.setEnabled(!files.isSelectionEmpty());
                    updateCount();
                }
            }
        };
        worker.execute();
    }

    private void showSelected() {
        SkillDocument selected = files.getSelectedValue();
        remove.setEnabled(selected != null && worker == null);
        path.setText(selected == null ? "Preview" : selected.file().toString());
        preview.setText(selected == null ? "" : selected.text());
        preview.setCaretPosition(0);
    }

    private void removeSelected() {
        int index = files.getSelectedIndex();
        if (index < 0) {
            return;
        }
        library.remove(index);
        if (!library.isEmpty()) {
            files.setSelectedIndex(Math.min(index, library.size() - 1));
        }
        updateCount();
        status.setText("Removed from this session.");
    }

    private void updateCount() {
        count.setText(library.size() + (library.size() == 1 ? " file" : " files"));
    }

    void close() {
        closed = true;
        if (worker != null) {
            worker.cancel(true);
        }
        library.clear();
        preview.setText("");
    }
}
