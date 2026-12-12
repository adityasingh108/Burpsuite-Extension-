package dev.burpscope;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Function;

final class ReviewWorkbench extends JPanel {
    enum Evidence {
        VISIBLE("Filtered capture"), ATTACHED("Attached selection");

        private final String label;
        Evidence(String label) { this.label = label; }
        @Override public String toString() { return label; }
    }

    private static final List<String> DEFAULT_CHECKLIST = List.of(
            "Confirm the intended origin is in Burp Target scope.",
            "Confirm capture covers the relevant application flows.",
            "Review the observations and note evidence before reporting."
    );

    private final Function<Evidence, List<CaptureStore.Row>> evidence;
    private final JTextArea findings = textArea(false);
    private final JTextArea notes = textArea(true);
    private final JTextArea providerDraft = textArea(false);
    private final JLabel status = new JLabel(" ");
    private final JLabel checklistStatus = new JLabel(" ");
    private final JPanel checklist = new JPanel();
    private final List<JCheckBox> checklistItems = new ArrayList<>();
    private final JComboBox<Evidence> source = new JComboBox<>(Evidence.values());
    private final JComboBox<ReportClient.Draft> draftType = new JComboBox<>(ReportClient.Draft.values());
    private final JTextField baseUrl = new JTextField("https://openrouter.ai/api/v1");
    private final JTextField model = new JTextField();
    private final JPasswordField apiKey = new JPasswordField();
    private final JButton draftButton = new JButton("Draft with model");
    private SwingWorker<String, Void> pendingDraft;
    private PassiveReview report;
    private Instant reviewedAt;
    private String reportSource;

    ReviewWorkbench(Function<Evidence, List<CaptureStore.Row>> evidence) {
        super(new BorderLayout(0, 8));
        this.evidence = evidence;

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEADING));
        JLabel sourceLabel = new JLabel("Evidence");
        sourceLabel.setLabelFor(source);
        JButton run = new JButton("Run passive review");
        run.addActionListener(event -> runReview());
        JButton export = new JButton("Export text report");
        export.addActionListener(event -> exportReport());
        source.addActionListener(event -> resetReview());
        toolbar.add(sourceLabel);
        toolbar.add(source);
        toolbar.add(run);
        toolbar.add(export);

        JTabbedPane details = new JTabbedPane();
        details.addTab("Observations", new JScrollPane(findings));
        details.addTab("Checklist", checklistPanel());
        details.addTab("Analyst notes", new JScrollPane(notes));
        details.addTab("Model draft", draftPanel());
        add(toolbar, BorderLayout.NORTH);
        add(details, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        showChecklist(DEFAULT_CHECKLIST);
        resetReview();
    }

    JPanel modelSettings() {
        JPanel form = new JPanel(new GridLayout(0, 2, 8, 8));
        addField(form, "Provider base URL", baseUrl);
        addField(form, "Model", model);
        addField(form, "API key (optional)", apiKey);
        JPanel wrapper = new JPanel(new BorderLayout(0, 8));
        wrapper.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        wrapper.add(form, BorderLayout.NORTH);
        wrapper.add(new JLabel("Model drafts send aggregate counts. Settings and keys last for this session."), BorderLayout.CENTER);
        return wrapper;
    }

    private static void addField(JPanel form, String caption, JTextField field) {
        JLabel label = new JLabel(caption);
        label.setLabelFor(field);
        form.add(label);
        form.add(field);
    }

    private JPanel checklistPanel() {
        JButton load = new JButton("Load checklist");
        load.addActionListener(event -> loadChecklist());
        JButton reset = new JButton("Use default checklist");
        reset.addActionListener(event -> {
            showChecklist(DEFAULT_CHECKLIST);
            checklistStatus.setText("Default checklist loaded.");
        });
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING));
        controls.add(load);
        controls.add(reset);
        controls.add(checklistStatus);
        checklist.setLayout(new BoxLayout(checklist, BoxLayout.Y_AXIS));
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(controls, BorderLayout.NORTH);
        panel.add(new JScrollPane(checklist), BorderLayout.CENTER);
        return panel;
    }

    private void showChecklist(List<String> lines) {
        checklistItems.clear();
        checklist.removeAll();
        for (String line : lines) {
            JCheckBox item = new JCheckBox();
            item.putClientProperty("html.disable", Boolean.TRUE);
            item.setText(line);
            checklistItems.add(item);
            checklist.add(item);
        }
        checklist.revalidate();
        checklist.repaint();
    }

    private void loadChecklist() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Open a UTF-8 text checklist");
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try (var input = Files.newInputStream(chooser.getSelectedFile().toPath())) {
            int limit = 32 * 1024;
            byte[] bytes = input.readNBytes(limit + 1);
            if (bytes.length > limit) {
                checklistStatus.setText("Checklist exceeds 32 KB.");
                return;
            }
            List<String> lines = new String(bytes, StandardCharsets.UTF_8).lines().map(String::strip)
                    .filter(line -> !line.isEmpty()).toList();
            if (lines.isEmpty() || lines.size() > 100 || lines.stream().anyMatch(line -> line.length() > 240)) {
                checklistStatus.setText("Use 1–100 nonempty lines with up to 240 characters each.");
                return;
            }
            showChecklist(lines);
            checklistStatus.setText("Loaded " + lines.size() + " checklist items for manual review.");
        } catch (IOException exception) {
            checklistStatus.setText("Could not read the checklist.");
        }
    }

    private JPanel draftPanel() {
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING));
        controls.add(draftType);
        controls.add(draftButton);
        draftButton.addActionListener(event -> startDraft());
        JPanel panel = new JPanel(new BorderLayout());
        panel.add(controls, BorderLayout.NORTH);
        panel.add(new JScrollPane(providerDraft), BorderLayout.CENTER);
        return panel;
    }

    private void runReview() {
        Evidence selected = (Evidence) source.getSelectedItem();
        List<CaptureStore.Row> rows = evidence.apply(selected);
        resetReview();
        if (rows.isEmpty()) {
            status.setText("There is no metadata in the selected evidence.");
            return;
        }
        report = PassiveReview.from(rows);
        reviewedAt = Instant.now();
        reportSource = selected.toString();
        findings.setText(report.findings());
        findings.setCaretPosition(0);
        draftButton.setEnabled(true);
        status.setText("Reviewed " + report.observations() + " observations from " + reportSource + ".");
    }

    private void startDraft() {
        if (report == null || pendingDraft != null) {
            return;
        }
        char[] key = apiKey.getPassword();
        ReportClient client;
        try {
            client = new ReportClient(baseUrl.getText(), model.getText(), new String(key));
        } catch (IllegalArgumentException exception) {
            status.setText(exception.getMessage());
            return;
        } finally {
            Arrays.fill(key, '\0');
        }
        PassiveReview snapshot = report;
        if (JOptionPane.showConfirmDialog(this, "Send these counts to the configured model provider?\n\n"
                + snapshot.aggregate(), "Send aggregate counts", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION
                || report != snapshot) {
            return;
        }
        ReportClient.Draft type = (ReportClient.Draft) draftType.getSelectedItem();
        draftButton.setEnabled(false);
        providerDraft.setText("");
        status.setText("Waiting for model provider…");
        pendingDraft = new SwingWorker<>() {
            @Override
            protected String doInBackground() throws IOException {
                return client.draft(snapshot, type);
            }

            @Override
            protected void done() {
                if (pendingDraft != this) {
                    return;
                }
                pendingDraft = null;
                draftButton.setEnabled(true);
                try {
                    providerDraft.setText(get());
                    providerDraft.setCaretPosition(0);
                    status.setText("Model request finished.");
                } catch (ExecutionException exception) {
                    status.setText("Could not contact the model provider.");
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    status.setText("Model request interrupted.");
                }
            }
        };
        pendingDraft.execute();
    }

    private void exportReport() {
        PassiveReview snapshot = report;
        if (snapshot == null) {
            status.setText("Run a passive review before exporting.");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Export BugBounty3.0 report");
        chooser.setSelectedFile(new java.io.File("BugBounty3.0.txt"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION || report != snapshot) {
            return;
        }
        StringBuilder contents = new StringBuilder("BugBounty3.0\n")
                .append("Reviewed: ").append(reviewedAt).append('\n')
                .append("Evidence: ").append(reportSource).append("\n\n")
                .append(report.findings()).append("\nChecklist\n");
        for (JCheckBox item : checklistItems) {
            contents.append(item.isSelected() ? "[x] " : "[ ] ").append(item.getText()).append('\n');
        }
        if (!notes.getText().isBlank()) {
            contents.append("\nAnalyst notes\n").append(notes.getText()).append('\n');
        }
        if (!providerDraft.getText().isBlank()) {
            contents.append("\nProvider output\n").append(providerDraft.getText()).append('\n');
        }
        try {
            Files.writeString(chooser.getSelectedFile().toPath(), contents, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE);
            status.setText("Report exported.");
        } catch (java.nio.file.FileAlreadyExistsException exception) {
            status.setText("Choose a new filename to export the report.");
        } catch (IOException exception) {
            status.setText("Could not write the report.");
        }
    }

    void clearSession() {
        resetReview();
        notes.setText("");
        checklistItems.forEach(item -> item.setSelected(false));
    }

    void resetReview() {
        if (pendingDraft != null) {
            pendingDraft.cancel(true);
            pendingDraft = null;
        }
        draftButton.setEnabled(false);
        report = null;
        findings.setText("");
        providerDraft.setText("");
        status.setText(" ");
    }

    void close() {
        clearSession();
        apiKey.setText("");
    }

    private static JTextArea textArea(boolean editable) {
        JTextArea area = new JTextArea(12, 48);
        area.setEditable(editable);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        return area;
    }
}
