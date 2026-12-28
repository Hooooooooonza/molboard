package molboard;

import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** An open document with its undo history. */
final class Doc {
    private static final int LIMIT = 200;
    private static int counter;

    List<Page> pages = new ArrayList<>(List.of(new Page()));
    int cur;
    /** Paper size and margin, mm. */
    double width = 210, height = 297, margin = 12.7;
    File file;
    /** View settings that belong to the document. */
    boolean aromatic, stereoLabels;
    String title = "untitled" + (++counter);
    boolean dirty;
    /** Bumped with every change, so autosave can tell whether there is something new. */
    long revision;

    private record State(List<Page> pages, int cur, double w, double h) {}

    private final Deque<State> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();

    Page page() {
        return pages.get(cur);
    }

    String name() {
        return file != null ? file.getName() : title;
    }

    private State snap() {
        List<Page> l = new ArrayList<>();
        for (Page p : pages) l.add(p.copy());
        return new State(l, cur, width, height);
    }

    private void restore(State s) {
        pages = new ArrayList<>(s.pages);
        cur = s.cur;
        width = s.w;
        height = s.h;
        touched();
    }

    /** Call before every modification. */
    void checkpoint() {
        undo.push(snap());
        if (undo.size() > LIMIT) undo.removeLast();
        redo.clear();
        touched();
    }

    /** Marks a change that is not part of the undo history. */
    void touched() {
        dirty = true;
        revision++;
    }

    /** Gives objects that follow the default look this look of their own, also in the undo history. */
    void freeze(Look l) {
        List<Page> all = new ArrayList<>(pages);
        undo.forEach(s -> all.addAll(s.pages));
        redo.forEach(s -> all.addAll(s.pages));
        for (Page p : all) {
            for (Atom a : p.atoms) if (a.look == null) a.look = l;
            for (Bond b : p.bonds) if (b.look == null) b.look = l;
        }
    }

    /** Takes back the last checkpoint when it turned out that nothing was changed. */
    void undoEmpty() {
        if (!undo.isEmpty()) restore(undo.pop());
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    void undo() {
        if (undo.isEmpty()) return;
        redo.push(snap());
        restore(undo.pop());
    }

    void redo() {
        if (redo.isEmpty()) return;
        undo.push(snap());
        restore(redo.pop());
    }
}
