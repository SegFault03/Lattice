package com.segfault03.ideadb.state;

import com.intellij.openapi.components.*;
import com.intellij.openapi.project.Project;
import com.segfault03.ideadb.grid.ColumnLayout;

import java.util.*;

/** Per-table column layouts (order, hidden, pinned, widths) belong to the local project workspace, like drafts. */
@State(name = "LatticeColumnLayouts", storages = @Storage(StoragePathMacros.WORKSPACE_FILE))
public final class ColumnLayoutState implements PersistentStateComponent<ColumnLayoutState.State> {
    public static final class State { public Map<String, Layout> layouts = new LinkedHashMap<>(); }
    public static final class Layout {
        public List<String> order = new ArrayList<>();
        public List<String> hidden = new ArrayList<>();
        public List<String> pinned = new ArrayList<>();
        public Map<String, Integer> widths = new LinkedHashMap<>();
    }

    private State state = new State();

    public static ColumnLayoutState getInstance(Project project) { return project.getService(ColumnLayoutState.class); }

    /** A snapshot: stored layouts are replaced, never changed in place, so a shallow copy is enough. */
    @Override public synchronized State getState() {
        State snapshot = new State();
        snapshot.layouts.putAll(state.layouts);
        return snapshot;
    }
    @Override public synchronized void loadState(State loaded) { state = loaded == null ? new State() : loaded; }

    /** Layouts are keyed like drafts: {@code table:<connection id>:<database>:<table>}. */
    public synchronized ColumnLayout get(String key) {
        Layout layout = state.layouts.get(key);
        if (layout == null) return null;
        return new ColumnLayout(layout.order, new LinkedHashSet<>(layout.hidden), new LinkedHashSet<>(layout.pinned), layout.widths);
    }

    public synchronized void put(String key, ColumnLayout layout) {
        if (layout == null) { state.layouts.remove(key); return; }
        Layout stored = new Layout();
        stored.order.addAll(layout.order());
        stored.hidden.addAll(layout.hidden());
        stored.pinned.addAll(layout.pinned());
        stored.widths.putAll(layout.widths());
        state.layouts.put(key, stored);
    }

    public synchronized void move(String source, String target) {
        Layout layout = state.layouts.remove(source);
        if (layout != null) state.layouts.put(target, layout);
    }

    public synchronized void removeConnection(String connectionId) {
        state.layouts.keySet().removeIf(key -> key.startsWith("table:" + connectionId + ":"));
    }
}
