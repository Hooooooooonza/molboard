package molboard;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.Locale;

/** Editable stoichiometry table; every change recalculates the rest. */
final class ReactionDialog extends JDialog {
    private static final String[] COLUMNS = {"Role", "Formula", "M, g/mol", "Coefficient", "Equivalents", "Amount, mmol", "Mass, g", "Density, g/ml", "Volume, ml", "Purity, %", "Yield, %"};
    private static final int COEF = 3, EQ = 4, MMOL = 5, MASS = 6, DENSITY = 7, VOLUME = 8, PURITY = 9, YIELD = 10;

    private final Reaction reaction;
    private final JCheckBox scale = new JCheckBox("Scale the whole reaction when an amount changes", true);
    private final JLabel equation = new JLabel(), note = new JLabel();
    private final Model model = new Model();

    ReactionDialog(Window owner, Reaction r, java.util.function.Consumer<String> insert) {
        super(owner, "Reaction Calculator");
        reaction = r;
        JTable t = new JTable(model);
        t.setRowHeight(26);
        t.putClientProperty("terminateEditOnFocusLost", true);
        t.setCellSelectionEnabled(true);
        t.setShowGrid(true);
        DefaultTableCellRenderer look = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable x, Object v, boolean sel, boolean focus, int row, int col) {
                JLabel c = (JLabel) super.getTableCellRendererComponent(x, v, sel, focus, row, col);
                c.setHorizontalAlignment(col < 2 ? LEFT : RIGHT);
                c.setFont(c.getFont().deriveFont(reaction.limiting(reaction.rows.get(row)) ? Font.BOLD : Font.PLAIN));
                if (!sel) c.setForeground(UIManager.getColor(model.isCellEditable(row, col) ? "Table.foreground" : "Label.disabledForeground"));
                return c;
            }
        };
        t.setDefaultRenderer(Object.class, look);
        int[] widths = {75, 120, 80, 85, 90, 105, 80, 110, 85, 75, 70};
        for (int i = 0; i < widths.length; i++) t.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
        equation.setFont(equation.getFont().deriveFont(Font.BOLD, 15f));
        JPanel top = new JPanel(new GridLayout(0, 1, 0, 4));
        top.setBorder(BorderFactory.createEmptyBorder(10, 12, 8, 12));
        top.add(equation);
        top.add(note);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(button("Reset", () -> {
            for (Reaction.Row q : r.rows) {
                q.purity = q.yield = 100;
                q.density = 0;
            }
            r.balance();
            r.reset();
        }));
        buttons.add(button("Copy Table", () -> getToolkit().getSystemClipboard().setContents(new StringSelection(table()), null)));
        buttons.add(button("Insert into Page", () -> insert.accept(summary())));
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBorder(BorderFactory.createEmptyBorder(2, 8, 4, 8));
        bottom.add(scale, BorderLayout.WEST);
        bottom.add(buttons, BorderLayout.EAST);
        add(top, BorderLayout.NORTH);
        add(new JScrollPane(t));
        add(bottom, BorderLayout.SOUTH);
        refresh();
        setSize(1040, Math.min(560, 230 + 26 * r.rows.size()));
        setLocationRelativeTo(owner);
        Dialogs.closeOnEscape(this);
    }

    private JButton button(String s, Runnable r) {
        JButton b = new JButton(s);
        b.addActionListener(e -> {
            r.run();
            refresh();
        });
        return b;
    }

    private void refresh() {
        equation.setText(reaction.equation());
        note.setText(reaction.balanced ? "Balanced. The limiting reactant is in bold."
                : "Not balanced: a by-product may be missing in the drawing. You can set the coefficients by hand.");
        note.setForeground(reaction.balanced ? UIManager.getColor("Label.foreground") : Painter.ERROR);
        model.fireTableRowsUpdated(0, reaction.rows.size() - 1);
    }

    static String number(double v) {
        if (Double.isNaN(v)) return "";
        if (v == 0) return "0";
        int digits = Math.max(0, 3 - (int) Math.floor(Math.log10(Math.abs(v))));
        String s = String.format(Locale.ROOT, "%." + Math.min(digits, 9) + "f", v);
        return s.contains(".") ? s.replaceAll("\\.?0+$", "") : s;
    }

    private String table() {
        StringBuilder b = new StringBuilder(String.join("\t", COLUMNS)).append('\n');
        for (int i = 0; i < model.getRowCount(); i++)
            for (int j = 0; j < COLUMNS.length; j++) b.append(model.getValueAt(i, j)).append(j + 1 < COLUMNS.length ? '\t' : '\n');
        return b.toString();
    }

    private String summary() {
        StringBuilder b = new StringBuilder();
        for (Reaction.Row r : reaction.rows) {
            b.append(b.isEmpty() ? "" : "\n").append(r.formula).append(":  ").append(number(r.mass())).append(" g,  ").append(number(r.moles * 1000)).append(" mmol");
            if (r.density > 0) b.append(",  ").append(number(r.volume())).append(" ml");
            if (r.role == Reaction.Role.PRODUCT) b.append(",  yield ").append(number(r.yield)).append(" %");
            else b.append(",  ").append(number(reaction.equivalents(r))).append(" eq.");
        }
        return b.toString();
    }

    private final class Model extends AbstractTableModel {
        public int getRowCount() {
            return reaction.rows.size();
        }

        public int getColumnCount() {
            return COLUMNS.length;
        }

        @Override
        public String getColumnName(int c) {
            return COLUMNS[c];
        }

        @Override
        public boolean isCellEditable(int row, int c) {
            Reaction.Row r = reaction.rows.get(row);
            boolean product = r.role == Reaction.Role.PRODUCT;
            return switch (c) {
                case COEF, MMOL, MASS, DENSITY -> true;
                case EQ, PURITY -> !product;
                case VOLUME -> r.density > 0;
                case YIELD -> product;
                default -> false;
            };
        }

        public Object getValueAt(int row, int c) {
            Reaction.Row r = reaction.rows.get(row);
            boolean product = r.role == Reaction.Role.PRODUCT;
            return switch (c) {
                case 0 -> product ? "Product" : r.role == Reaction.Role.AGENT ? "Reagent" : "Reactant";
                case 1 -> r.formula;
                case 2 -> String.format(Locale.ROOT, "%.3f", r.molarMass);
                case COEF -> String.valueOf(r.coef);
                case EQ -> product ? "" : number(reaction.equivalents(r));
                case MMOL -> number(r.moles * 1000);
                case MASS -> number(r.mass());
                case DENSITY -> r.density > 0 ? number(r.density) : "";
                case VOLUME -> number(r.volume());
                case PURITY -> product ? "" : number(r.purity);
                default -> product ? number(r.yield) : "";
            };
        }

        @Override
        public void setValueAt(Object v, int row, int c) {
            String s = v.toString().trim().replace(',', '.');
            if (s.equals(getValueAt(row, c))) return;
            Reaction.Row r = reaction.rows.get(row);
            try {
                double x = s.isEmpty() && c == DENSITY ? 0 : Double.parseDouble(s);
                boolean all = scale.isSelected();
                switch (c) {
                    case COEF -> {
                        if (x != Math.rint(x)) throw new IllegalArgumentException("The coefficient must be a whole number");
                        reaction.setCoefficient(r, (int) x);
                    }
                    case EQ -> reaction.setEquivalents(r, x);
                    case MMOL -> reaction.setMoles(r, x / 1000, all);
                    case MASS -> reaction.setMass(r, x, all);
                    case VOLUME -> reaction.setVolume(r, x, all);
                    case DENSITY -> {
                        if (!(x >= 0) || x > 30) throw new IllegalArgumentException("The density must be between 0 and 30 g/ml");
                        r.density = x;
                    }
                    case PURITY -> {
                        if (!(x > 0) || x > 100) throw new IllegalArgumentException("The purity must be between 0 and 100 %");
                        r.purity = x;
                    }
                    case YIELD -> {
                        if (!(x > 0) || x > 100) throw new IllegalArgumentException("The yield must be between 0 and 100 %");
                        r.yield = x;
                        reaction.update();
                    }
                    default -> { }
                }
                SwingUtilities.invokeLater(ReactionDialog.this::refresh);
            } catch (NumberFormatException e) {
                Dialogs.error(ReactionDialog.this, new Exception("\"" + v + "\" is not a number"));
            } catch (IllegalArgumentException e) {
                Dialogs.error(ReactionDialog.this, e);
            }
        }
    }
}
