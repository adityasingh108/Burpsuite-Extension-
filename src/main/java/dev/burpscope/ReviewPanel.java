package dev.burpscope;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.net.SocketTimeoutException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

final class ReviewPanel extends JPanel {
    private final CaptureStore store;
    private final Supplier<String> importSiteMap;
    private final Supplier<String> importProxyHistory;
    private final ReviewWorkbench workbench;
    private final SkillsPanel skills = new SkillsPanel();
    private final CaptureTable model = new CaptureTable();
    private final JLabel count = new JLabel("0 shown");
    private final JLabel importStatus = new JLabel(" ");
    private final JTextField filter = new JTextField(20);
    private final JCheckBox exact = new JCheckBox("Exact origin");
    private final JTable table = new JTable(model);
    private final TableRowSorter<CaptureTable> sorter = new TableRowSorter<>(model);
    private final Timer refresh = new Timer(400, event -> refreshRows());
    private final JPasswordField token = new JPasswordField(30);
    private SwingWorker<String, Void> importWorker;
    private SwingWorker<String, Void> probeWorker;
    private long revision = -1;
    private CaptureStore.Snapshot snapshot;
    private boolean closed;

    ReviewPanel(CaptureStore store, Supplier<String> importSiteMap, Supplier<String> importProxyHistory) {
        super(new BorderLayout());
        this.store = store;
        this.importSiteMap = importSiteMap;
        this.importProxyHistory = importProxyHistory;
        this.workbench = new ReviewWorkbench(this::reviewEvidence);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Targets", new TargetsPanel());
        tabs.addTab("Workspace", workspace());
        tabs.addTab("Skills", skills);
        JTabbedPane integrations = new JTabbedPane();
        integrations.addTab("Model provider", workbench.modelSettings());
        integrations.addTab("MCP connection", mcpTab());
        tabs.addTab("Settings", integrations);
        add(tabs, BorderLayout.CENTER);
        refresh.start();
    }

    private JPanel workspace() {
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING));
        JToggleButton live = new JToggleButton("Start live capture");
        live.addActionListener(event -> {
            store.setEnabled(live.isSelected());
            live.setText(live.isSelected() ? "Pause live capture" : "Start live capture");
        });

        JButton importButton = new JButton("Import site map");
        JButton history = new JButton("Import Proxy history");
        importButton.addActionListener(event -> {
            if (importWorker == null || importWorker.isDone()) {
                importButton.setEnabled(false);
                importWorker = run(importButton, importStatus, "Importing in-scope site map entries…",
                        importSiteMap, "Site map import failed.");
            }
        });
        history.addActionListener(event -> {
            if (importWorker == null || importWorker.isDone()) {
                history.setEnabled(false);
                importWorker = run(history, importStatus, "Importing in-scope Proxy history…",
                        importProxyHistory, "Proxy history import failed.");
            }
        });
        JButton clear = new JButton("Clear capture");
        clear.addActionListener(event -> {
            store.clear();
            importStatus.setText("Capture cleared.");
            refreshRows();
        });

        JButton apply = new JButton("Filter");
        apply.addActionListener(event -> applyFilter());
        filter.addActionListener(event -> applyFilter());
        exact.addActionListener(event -> applyFilter());
        JButton useOrigin = new JButton("Use selected origin");
        useOrigin.addActionListener(event -> {
            int viewRow = table.getSelectedRow();
            if (viewRow < 0) {
                importStatus.setText("Select a capture row first.");
                return;
            }
            filter.setText(model.rows.get(table.convertRowIndexToModel(viewRow)).origin());
            exact.setSelected(true);
            applyFilter();
        });
        JButton clearAttached = new JButton("Clear attached");
        clearAttached.addActionListener(event -> {
            store.clearSelection();
            workbench.resetReview();
            refreshRows();
        });
        JLabel filterLabel = new JLabel("Origin");
        filterLabel.setLabelFor(filter);
        JLabel brand = new JLabel("BugBounty3.0");
        brand.setFont(brand.getFont().deriveFont(java.awt.Font.BOLD, 16f));
        brand.setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 12));
        controls.add(brand);
        controls.add(live);
        controls.add(importButton);
        controls.add(history);
        controls.add(clearAttached);
        controls.add(clear);
        JPanel filters = new JPanel(new FlowLayout(FlowLayout.LEADING));
        filters.add(filterLabel);
        filters.add(filter);
        filters.add(exact);
        filters.add(apply);
        filters.add(useOrigin);
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.add(controls);
        top.add(filters);

        table.setRowSorter(sorter);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.DESCENDING)));
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.add(count, BorderLayout.WEST);
        footer.add(importStatus, BorderLayout.CENTER);
        panel.add(top, BorderLayout.NORTH);
        table.setRowHeight(Math.max(table.getRowHeight(), 25));
        table.setFillsViewportHeight(true);
        table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        int[] widths = {225, 190, 80, 270, 115, 65};
        for (int i = 0; i < widths.length; i++) {
            table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        }
        table.moveColumn(5, 0);
        table.moveColumn(1, 5);
        JScrollPane traffic = new JScrollPane(table);
        traffic.setBorder(BorderFactory.createTitledBorder("HTTP observations"));
        workbench.setBorder(BorderFactory.createTitledBorder("Review"));
        JScrollPane review = new JScrollPane(workbench);
        review.setBorder(BorderFactory.createEmptyBorder());
        review.setPreferredSize(new java.awt.Dimension(560, 430));
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, review, traffic);
        split.setResizeWeight(0.4);
        split.setOneTouchExpandable(true);
        panel.add(split, BorderLayout.CENTER);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private JPanel mcpTab() {
        JPanel body = new JPanel(new GridBagLayout());
        JTextField endpoint = new JTextField("http://127.0.0.1:8765/mcp", 36);
        JLabel status = new JLabel(" ");
        JButton check = new JButton("Check connection");
        check.addActionListener(event -> {
            char[] password = token.getPassword();
            try {
                McpClient client = new McpClient(endpoint.getText(), new String(password));
                token.setText("");
                check.setEnabled(false);
                probeWorker = run(check, status, "Checking MCP connection…", () -> {
                    try {
                        return client.probe().describe();
                    } catch (SocketTimeoutException exception) {
                        return "MCP connection timed out.";
                    } catch (McpClient.ProbeException exception) {
                        return exception.getMessage();
                    } catch (java.io.IOException exception) {
                        return "MCP connection failed. Check the endpoint, TLS, and server availability.";
                    }
                }, "MCP connection check failed.");
            } catch (IllegalArgumentException exception) {
                status.setText(exception.getMessage());
            } finally {
                Arrays.fill(password, '\0');
            }
        });

        GridBagConstraints label = new GridBagConstraints();
        label.anchor = GridBagConstraints.LINE_START;
        label.insets = new Insets(4, 8, 4, 8);
        GridBagConstraints field = (GridBagConstraints) label.clone();
        field.gridx = 1;
        field.fill = GridBagConstraints.HORIZONTAL;
        JLabel endpointLabel = new JLabel("MCP endpoint");
        endpointLabel.setLabelFor(endpoint);
        JLabel tokenLabel = new JLabel("Bearer token (optional)");
        tokenLabel.setLabelFor(token);
        body.add(endpointLabel, label);
        body.add(endpoint, field);
        label.gridy = 1;
        field.gridy = 1;
        body.add(tokenLabel, label);
        body.add(token, field);
        field.gridy = 2;
        body.add(check, field);
        field.gridx = 0;
        field.gridy = 3;
        field.gridwidth = 2;
        body.add(new JLabel("Checks the server handshake and tool availability. Capture data stays in Burp."), field);
        field.gridy = 4;
        body.add(status, field);

        JPanel panel = new JPanel(new BorderLayout());
        panel.add(body, BorderLayout.NORTH);
        return panel;
    }

    private SwingWorker<String, Void> run(JButton button, JLabel status, String pending,
                                          Supplier<String> task, String failure) {
        status.setText(pending);
        SwingWorker<String, Void> worker = new SwingWorker<>() {
            @Override
            protected String doInBackground() {
                return task.get();
            }

            @Override
            protected void done() {
                if (closed || isCancelled()) {
                    return;
                }
                try {
                    status.setText(get());
                } catch (ExecutionException exception) {
                    status.setText(failure);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    status.setText(failure);
                } finally {
                    button.setEnabled(true);
                    refreshRows();
                }
            }
        };
        worker.execute();
        return worker;
    }

    private void applyFilter() {
        String query = filter.getText().strip().toLowerCase(Locale.ROOT);
        boolean exactOrigin = exact.isSelected();
        sorter.setRowFilter(new RowFilter<>() {
            @Override
            public boolean include(Entry<? extends CaptureTable, ? extends Integer> entry) {
                String origin = entry.getStringValue(1).toLowerCase(Locale.ROOT);
                return query.isEmpty() || (exactOrigin ? origin.equals(query) : origin.contains(query));
            }
        });
        updateCount();
    }

    private void refreshRows() {
        CaptureStore.Snapshot changes = store.snapshotAfter(revision);
        if (changes != null) {
            if (snapshot != null && snapshot.generation() != changes.generation()) {
                workbench.clearSession();
            }
            snapshot = changes;
            revision = changes.revision();
            model.setRows(changes.rows());
            updateCount();
        }
    }

    private void updateCount() {
        if (snapshot == null) {
            return;
        }
        String description = table.getRowCount() + " shown / " + snapshot.rows().size() + " retained";
        if (snapshot.evicted() > 0) {
            description += " · " + snapshot.evicted() + " older live rows evicted";
        }
        if (snapshot.importLimited()) {
            description += " · At least one import reached its limit";
        }
        count.setText(description);
    }

    void close() {
        closed = true;
        refresh.stop();
        workbench.close();
        skills.close();
        token.setText("");
        if (importWorker != null) {
            importWorker.cancel(true);
        }
        if (probeWorker != null) {
            probeWorker.cancel(true);
        }
        model.setRows(List.of());
        snapshot = null;
    }

    private List<CaptureStore.Row> reviewEvidence(ReviewWorkbench.Evidence source) {
        refreshRows();
        if (source == ReviewWorkbench.Evidence.ATTACHED) {
            return model.rows.stream().filter(row -> row.source().equals("Selection")).toList();
        }
        List<CaptureStore.Row> visible = new java.util.ArrayList<>();
        for (int row = 0; row < table.getRowCount(); row++) {
            visible.add(model.rows.get(table.convertRowIndexToModel(row)));
        }
        return visible;
    }

    private static final class CaptureTable extends AbstractTableModel {
        private static final String[] COLUMNS = {"Observed (UTC)", "Origin", "Method", "Path", "Source", "Status"};
        private List<CaptureStore.Row> rows = List.of();

        void setRows(List<CaptureStore.Row> rows) {
            this.rows = rows;
            fireTableDataChanged();
        }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return COLUMNS.length; }
        @Override public String getColumnName(int index) { return COLUMNS[index]; }

        @Override
        public Class<?> getColumnClass(int column) {
            return switch (column) {
                case 0 -> Instant.class;
                case 5 -> Integer.class;
                default -> String.class;
            };
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            CaptureStore.Row row = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> row.observed();
                case 1 -> row.origin();
                case 2 -> row.method();
                case 3 -> row.path();
                case 4 -> row.source();
                case 5 -> row.status();
                default -> throw new IllegalArgumentException("Unknown column: " + columnIndex);
            };
        }
    }
}
