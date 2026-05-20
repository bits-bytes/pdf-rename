import javax.swing.JOptionPane;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;

import java.util.ArrayList;
import java.util.List;
import java.awt.Desktop;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.BorderLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.swing.JFrame;

import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.BufferedReader;
import java.io.FileReader;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Main {

    static DefaultTableModel model;
    static boolean recursive = false;
    static JTable table;
    static JPopupMenu popup;
    static boolean renameFiles = false;

    static class GroupRule {

        String groupName;

        int order;

        List<String> regexList = new ArrayList<>();

        String value = null;
    }

    static List<GroupRule> groups = new ArrayList<>();

    public static void main(String[] args) {

        String rootPath = ".";

        if (args.length >= 1) {

            rootPath = args[0];
        }


        if (args.length >= 2 && args[1].equalsIgnoreCase("-r")) {

            recursive = true;
        }


        String finalRootPath = rootPath;

        try {
            Path checkPath = Paths.get(finalRootPath);

            if (!Files.exists(checkPath) || !Files.isDirectory(checkPath)
                    || !Files.isReadable(checkPath)) {
                JOptionPane.showMessageDialog(null,
                        "Fehler: Auf das Verzeichnis kann nicht zugegriffen werden!\nPfad: "
                                + checkPath.toAbsolutePath(),
                        "Verzeichnisfehler", JOptionPane.ERROR_MESSAGE);
                System.exit(1);
            }
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(null,
                    "Fehler: Der übergebene Pfad ist ungültig!\n" + ex.getMessage(), "Pfadfehler",
                    JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }

        SwingUtilities.invokeLater(() -> {

            try {

                loadConfig();

                createGui();

                new Thread(() -> {

                    try {

                        processDirectory(Paths.get(finalRootPath), recursive);
                    } catch (Exception ex) {

                        ex.printStackTrace();
                    }

                }).start();
            } catch (Exception ex) {

                ex.printStackTrace();
            }
        });
    }

    static void createGui() {

        JFrame frame = new JFrame("PDF Rename");

        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        model = new DefaultTableModel();

        model.addColumn("Originalname");
        model.addColumn("Status");
        model.addColumn("Keywords");
        model.addColumn("Neuer Name");
        model.addColumn("FullPath");

        table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(4).setMinWidth(0);
        table.getColumnModel().getColumn(4).setMaxWidth(0);
        table.getColumnModel().getColumn(4).setWidth(0);

        JScrollPane scroll = new JScrollPane(table);

        frame.add(scroll, BorderLayout.CENTER);

        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();

        int width = (int) (screen.width * 0.95);

        int height = (int) (screen.height * 0.90);

        frame.setSize(width, height);

        frame.setLocationRelativeTo(null);

        frame.setVisible(true);


        popup = new JPopupMenu();

        JMenuItem deleteItem = new JMenuItem("Löschen");

        popup.add(deleteItem);

        deleteItem.addActionListener(e -> {

            int row = table.getSelectedRow();
            int modelRow = table.convertRowIndexToModel(row);


            if (modelRow < 0) {
                return;
            }

            try {

                String fullPath = table.getValueAt(modelRow, 4).toString();

                Files.deleteIfExists(Paths.get(fullPath));

                model.removeRow(modelRow);

                System.out.println("Deleted: " + fullPath);
            } catch (Exception ex) {

                ex.printStackTrace();
            }
        });

        table.addMouseListener(new MouseAdapter() {

            @Override
            public void mousePressed(MouseEvent e) {

                if (e.getClickCount() >= 2) {

                    int row = table.rowAtPoint(e.getPoint());
                    int modelRow = table.convertRowIndexToModel(row);

                    int col = table.columnAtPoint(e.getPoint());

                    System.out.println("DOUBLE CLICK " + modelRow + " / " + col);

                    if (modelRow >= 0 && col == 0) {

                        try {

                            String fullPath = table.getValueAt(modelRow, 4).toString();

                            System.out.println(fullPath);

                            Desktop.getDesktop().open(new java.io.File(fullPath));
                        } catch (Exception ex) {

                            ex.printStackTrace();
                        }
                    }
                }
            }

            @Override
            public void mouseReleased(MouseEvent e) {

                if (e.isPopupTrigger()) {

                    showPopup(e);
                }
            }

            void showPopup(MouseEvent e) {

                int row = table.rowAtPoint(e.getPoint());
                int modelRow = table.convertRowIndexToModel(row);

                if (modelRow >= 0) {

                    table.setRowSelectionInterval(row, row);

                    popup.show(e.getComponent(), e.getX(), e.getY());
                }
            }
        });

    }

    static void processDirectory(Path root, boolean recursive) throws Exception {

        Stream<Path> stream;

        if (recursive) {

            stream = Files.walk(root);
        } else {

            stream = Files.list(root);
        }

        List<Path> pdfFiles = stream.filter(Files::isRegularFile)
                .filter(p -> p.toString().toLowerCase().endsWith(".pdf"))
                .collect(Collectors.toList());

        stream.close();

        for (Path pdf : pdfFiles) {

            handlePdf(pdf);
        }
        autoSizeColumns();
    }

    static void handlePdf(Path pdf) {

        try {

            String fileName = pdf.getFileName().toString();

            // Bereits umbenannt?
            if (fileName.matches("^\\d{4}-\\d{2}-\\d{2}.*")) {

                addRow(fileName, "alreadyRenamed", "", fileName, pdf.toString());

                return;
            }

            // PDF lesen
            String text = readPdfText(pdf);

            StringBuilder keywords = new StringBuilder();

            StringBuilder newName = new StringBuilder();

            // Gruppen abarbeiten
            for (GroupRule group : groups) {

                boolean found = false;

                for (String regex : group.regexList) {

                    Pattern pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);

                    Matcher matcher = pattern.matcher(text);

                    if (matcher.find()) {

                        String value;

                        // Fixwert?
                        if (group.value != null && !group.value.isEmpty()) {

                            value = group.value;
                        } else {

                            // Capture Group?
                            if (matcher.groupCount() >= 1) {

                                value = matcher.group(1).trim();
                            } else {

                                value = matcher.group().trim();
                            }
                        }

                        // Datum umwandeln
                        if (group.groupName.equalsIgnoreCase("Datum")) {

                            value = convertDate(value);
                        }

                        // Keywords
                        if (keywords.length() > 0) {

                            keywords.append(", ");

                            newName.append("_");
                        }

                        keywords.append(group.groupName + "=" + value);

                        newName.append(sanitize(value));

                        found = true;

                        break;
                    }
                }

                // nächste Gruppe
                if (found) {

                    continue;
                }
            }

            // Kein Treffer
            if (newName.length() == 0) {

                addRow(fileName, "noMatch", "", fileName, pdf.toString());

                return;
            }

            // Finaler Dateiname
            String finalName = newName + ".pdf";

            // Umbenennen?
            if (renameFiles) {

                Path target = pdf.resolveSibling(finalName);

                Files.move(pdf, target);

                pdf = target;
            }

            addRow(fileName, "OK", keywords.toString(), finalName, pdf.toString());
        } catch (Exception ex) {

            addRow(pdf.toString(), "error", ex.getMessage(), "", pdf.toString());
        }
    }

    static void addRow(String original, String status, String keywords, String newName,
            String fullPath) {

        model.addRow(new Object[] {original, status, keywords, newName, fullPath});
    }

    static void autoSizeColumns() {

        for (int col = 0; col < table.getColumnCount() - 1; col++) {

            int maxWidth = 50;

            for (int row = 0; row < table.getRowCount(); row++) {

                Object value = table.getValueAt(row, col);

                if (value != null) {

                    int width = table.getFontMetrics(table.getFont()).stringWidth(value.toString())
                            + 20;

                    maxWidth = Math.max(maxWidth, width);
                }
            }

            table.getColumnModel().getColumn(col).setPreferredWidth(maxWidth);
        }
    }

    static String readPdfText(Path pdf) throws Exception {

        PDDocument document = Loader.loadPDF(pdf.toFile());

        PDFTextStripper stripper = new PDFTextStripper();

        String text = stripper.getText(document);

        document.close();

        return text;
    }

    static void loadConfig() throws Exception {

        BufferedReader br = new BufferedReader(new FileReader("config.ini"));

        String line;

        GroupRule currentGroup = null;

        while ((line = br.readLine()) != null) {

            line = line.trim();

            if (line.isEmpty()) {
                continue;
            }

            // Global
            if (line.startsWith("Rename=")) {

                renameFiles = line.substring(7).trim().equalsIgnoreCase("true");
            }

            // Neue Section
            if (line.startsWith("[") && line.endsWith("]")) {

                String section = line.substring(1, line.length() - 1);

                // General Section
                if (section.equalsIgnoreCase("General")) {

                    currentGroup = null;
                } else {

                    currentGroup = new GroupRule();

                    currentGroup.groupName = section;

                    groups.add(currentGroup);
                }

                continue;
            }

            // Nur Gruppen weiterverarbeiten
            if (currentGroup == null) {
                continue;
            }

            // Order
            if (line.startsWith("Order=")) {

                currentGroup.order = Integer.parseInt(line.substring(6).trim());
            }

            // Regex
            if (line.startsWith("Regex")) {

                int pos = line.indexOf("=");

                if (pos >= 0) {

                    String regex = line.substring(pos + 1).trim();

                    currentGroup.regexList.add(regex);
                }
            }

            // Optionaler Fixwert
            if (line.startsWith("Value=")) {

                currentGroup.value = line.substring(6).trim();
            }
        }

        br.close();

        groups.sort((a, b) -> Integer.compare(a.order, b.order));

        System.out.println("Rename: " + renameFiles);

        System.out.println("Loaded groups: " + groups.size());
    }

    static String sanitize(String s) {

        return s.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    static String convertDate(String s) {

        if (s.matches("\\d{2}\\.\\d{2}\\.\\d{4}")) {

            String[] p = s.split("\\.");

            return p[2] + "-" + p[1] + "-" + p[0];
        }

        return s;
    }
}
