package mindustrytool.features.agentapi.services;

import arc.Core;
import arc.scene.Element;
import arc.scene.Group;
import arc.scene.ui.Button;
import arc.scene.ui.Dialog;
import arc.scene.ui.Label;
import arc.scene.ui.TextButton;
import arc.scene.ui.TextField;
import arc.util.Nullable;
import java.lang.ref.WeakReference;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class UiRefRegistry {

    public static final int MAX_REFS = 512;

    private final Map<String, WeakReference<Element>> refs = new LinkedHashMap<>();
    private final Map<String, String> labels = new LinkedHashMap<>();

    public synchronized void replaceSnapshot(Map<String, Element> snapshot, Map<String, String> snapshotLabels) {
        refs.clear();
        labels.clear();
        int count = 0;
        for (Map.Entry<String, Element> entry : snapshot.entrySet()) {
            if (count >= MAX_REFS) {
                break;
            }
            refs.put(entry.getKey(), new WeakReference<>(entry.getValue()));
            String label = snapshotLabels.get(entry.getKey());
            if (label != null && !label.isEmpty()) {
                labels.put(entry.getKey(), label);
            }
            count++;
        }
    }

    public synchronized void clear() {
        refs.clear();
        labels.clear();
    }

    public synchronized int size() {
        return refs.size();
    }

    public synchronized @Nullable String labelForRef(@Nullable String ref) {
        return ref != null ? labels.get(ref) : null;
    }

    public @Nullable Element resolve(@Nullable String ref, @Nullable String name, @Nullable String text) {
        if (ref != null && !ref.trim().isEmpty()) {
            Element byRef = lookupRef(ref.trim());
            if (byRef != null) {
                return byRef;
            }
        }
        Element root = Core.scene != null ? Core.scene.root : null;
        if (root == null) {
            return null;
        }
        if (name != null && !name.trim().isEmpty()) {
            Element byName = findByName(root, name.trim(), 0, new IdentityHashMap<>());
            if (byName != null) {
                return byName;
            }
        }
        if (text != null && !text.trim().isEmpty()) {
            String query = text.trim().toLowerCase(Locale.ROOT);
            Element searchRoot = topVisibleDialog(root);
            if (searchRoot != null) {
                Element dialogExact = findByText(searchRoot, query, true, 0, new IdentityHashMap<>());
                if (dialogExact != null) {
                    return dialogExact;
                }
                Element dialogPartial = findByText(searchRoot, query, false, 0, new IdentityHashMap<>());
                if (dialogPartial != null) {
                    return dialogPartial;
                }
            }
            Element exact = findByText(root, query, true, 0, new IdentityHashMap<>());
            return exact != null ? exact : findByText(root, query, false, 0, new IdentityHashMap<>());
        }
        return null;
    }

    private static @Nullable Dialog topVisibleDialog(Element root) {
        if (!(root instanceof Group)) {
            return null;
        }
        Group group = (Group) root;
        for (int i = group.getChildren().size - 1; i >= 0; i--) {
            Element child = group.getChildren().get(i);
            if (child.visible && child instanceof Dialog) {
                return (Dialog) child;
            }
        }
        return null;
    }

    public synchronized @Nullable Element lookupRef(String ref) {
        WeakReference<Element> holder = refs.get(ref);
        if (holder == null) {
            return null;
        }
        Element element = holder.get();
        if (element == null) {
            refs.remove(ref);
            labels.remove(ref);
            return null;
        }
        return element;
    }

    private static @Nullable Element findByName(Element element, String target, int depth,
            Map<Element, Boolean> visited) {
        if (!element.visible || depth > 36 || visited.put(element, Boolean.TRUE) != null) {
            return null;
        }
        if (target.equals(element.name)) {
            return element;
        }
        if (element instanceof Group) {
            Group group = (Group) element;
            for (int i = group.getChildren().size - 1; i >= 0; i--) {
                Element found = findByName(group.getChildren().get(i), target, depth + 1, visited);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static @Nullable Element findByText(Element element, String lowerTarget, boolean exact, int depth,
            Map<Element, Boolean> visited) {
        if (!element.visible || depth > 36 || visited.put(element, Boolean.TRUE) != null) {
            return null;
        }
        if (element instanceof Group) {
            Group group = (Group) element;
            for (int i = 0; i < group.getChildren().size; i++) {
                Element found = findByText(group.getChildren().get(i), lowerTarget, exact, depth + 1, visited);
                if (found != null) {
                    return found;
                }
            }
        }
        String value = extractText(element);
        if (value != null && !value.isEmpty()) {
            String lower = value.toLowerCase(Locale.ROOT);
            boolean matched = exact ? lower.equals(lowerTarget) : lower.contains(lowerTarget);
            if (matched) {
                return element instanceof Label && element.parent instanceof Button ? element.parent : element;
            }
        }
        return null;
    }

    public static @Nullable String extractText(Element element) {
        if (element instanceof TextButton) {
            CharSequence seq = ((TextButton) element).getText();
            return seq != null ? seq.toString().trim() : null;
        }
        if (element instanceof Label) {
            CharSequence seq = ((Label) element).getText();
            return seq != null ? seq.toString().trim() : null;
        }
        if (element instanceof TextField) {
            String text = ((TextField) element).getText();
            return text != null ? text.trim() : null;
        }
        return null;
    }
}
