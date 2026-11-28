package ma.epoxymaroc.guardian;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.List;
import java.util.Locale;

/** Service d'accessibilité : lit l'écran, clique et écrit, uniquement à la demande de l'assistant. */
public class GuardianService extends AccessibilityService {
    public static volatile GuardianService inst;

    @Override protected void onServiceConnected() { inst = this; }
    @Override public boolean onUnbind(Intent intent) { inst = null; return super.onUnbind(intent); }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }
    @Override public void onInterrupt() { }

    public String dump() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "(aucune fenêtre lisible)";
        StringBuilder sb = new StringBuilder();
        walk(root, sb, 0);
        return sb.toString();
    }

    private void walk(AccessibilityNodeInfo n, StringBuilder sb, int depth) {
        if (n == null || sb.length() > 5000 || depth > 40) return;
        if (n.isPassword()) {
            sb.append("[champ mot de passe masqué]\n");
        } else {
            CharSequence t = n.getText();
            CharSequence d = n.getContentDescription();
            String label = t != null && t.length() > 0 ? t.toString() : (d != null ? d.toString() : "");
            if (!label.isEmpty() || n.isClickable() || n.isEditable()) {
                if (label.length() > 120) label = label.substring(0, 120);
                sb.append(n.isEditable() ? "[saisie] " : (n.isClickable() ? "[bouton] " : "")).append(label).append("\n");
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) walk(n.getChild(i), sb, depth + 1);
    }

    private AccessibilityNodeInfo findByLabel(AccessibilityNodeInfo node, String needle) {
        if (node == null) return null;
        CharSequence t = node.getText();
        CharSequence d = node.getContentDescription();
        String lo = needle.toLowerCase(Locale.ROOT);
        if ((t != null && t.toString().toLowerCase(Locale.ROOT).contains(lo))
            || (d != null && d.toString().toLowerCase(Locale.ROOT).contains(lo))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo r = findByLabel(node.getChild(i), needle);
            if (r != null) return r;
        }
        return null;
    }

    public boolean clickByText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        AccessibilityNodeInfo n = null;
        List<AccessibilityNodeInfo> l = root.findAccessibilityNodeInfosByText(text);
        if (l != null && !l.isEmpty()) n = l.get(0);
        if (n == null) n = findByLabel(root, text);
        while (n != null && !n.isClickable()) n = n.getParent();
        return n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    public String typeText(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return "ERROR: aucune fenêtre";
        AccessibilityNodeInfo n = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
        if (n == null) n = firstEditable(root);
        if (n == null) return "ERROR: aucun champ de saisie";
        if (n.isPassword()) return "ERROR: champ mot de passe refusé";
        Bundle b = new Bundle();
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b) ? "OK" : "ERROR: saisie refusée";
    }

    private AccessibilityNodeInfo firstEditable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isEditable() && !n.isPassword()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = firstEditable(n.getChild(i));
            if (r != null) return r;
        }
        return null;
    }

    public boolean global(String what) {
        switch (what) {
            case "back": return performGlobalAction(GLOBAL_ACTION_BACK);
            case "home": return performGlobalAction(GLOBAL_ACTION_HOME);
            case "recents": return performGlobalAction(GLOBAL_ACTION_RECENTS);
            case "notifications": return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS);
            default: return false;
        }
    }

    public boolean scroll(boolean forward) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        AccessibilityNodeInfo s = scrollable(root);
        if (s == null) return false;
        return s.performAction(forward ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
    }

    private AccessibilityNodeInfo scrollable(AccessibilityNodeInfo n) {
        if (n == null) return null;
        if (n.isScrollable()) return n;
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = scrollable(n.getChild(i));
            if (r != null) return r;
        }
        return null;
    }
}
