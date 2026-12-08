package ru.asrudoy.moischeta.core;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.Elements;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Построение правила по выбранному значению и поиск значения по правилу. */
public final class Extractor {

    private static final int LABEL_WORDS = 5;
    private static final int LABEL_LOOKBACK = 8;

    /** Разобранная страница: текстовые узлы и все числа/даты на ней. */
    public static final class Page {
        public final Document doc;
        public final String url;
        public final List<TextNode> nodes;
        public final List<TextScanner.Match> matches;

        public Page(Document doc, String url) {
            this.doc = doc;
            this.url = url;
            Element root = doc.body() != null ? doc.body() : doc;
            this.nodes = TextScanner.textNodes(root);
            this.matches = TextScanner.scan(nodes);
        }
    }

    private Extractor() {
    }

    // ---------- правило из выбранного значения ----------

    public static ValueRule buildRule(Page page, TextScanner.Match m) {
        ValueRule r = new ValueRule();
        r.kind = m.kind;
        r.pageUrl = page.url;
        r.sample = m.text.trim();
        r.label = labelFor(page, m);
        int li = 0;
        if (!r.label.isEmpty()) {
            for (TextScanner.Match o : page.matches) {
                if (o == m) break;
                if (o.kind == m.kind && r.label.equals(labelFor(page, o))) li++;
            }
        }
        r.labelIndex = li;
        Element parent = parentOf(page, m);
        r.cssPath = parent == null ? "" : cssPath(parent);
        r.matchIndex = indexInElement(page, parent, m);
        return r;
    }

    // ---------- поиск значения по правилу ----------

    public static TextScanner.Match find(Page page, ValueRule r) {
        if (r == null) return null;
        if (r.label != null && !r.label.isEmpty()) {
            List<TextScanner.Match> byLabel = new ArrayList<>();
            for (TextScanner.Match o : page.matches) {
                if (o.kind == r.kind && r.label.equals(labelFor(page, o))) byLabel.add(o);
            }
            if (byLabel.size() == 1) return byLabel.get(0);
            if (byLabel.size() > 1) {
                List<TextScanner.Match> samePath = new ArrayList<>();
                for (TextScanner.Match o : byLabel) {
                    Element p = parentOf(page, o);
                    if (p != null && cssPath(p).equals(r.cssPath)) samePath.add(o);
                }
                if (samePath.size() == 1) return samePath.get(0);
                return byLabel.get(Math.min(r.labelIndex, byLabel.size() - 1));
            }
        }
        // запасной путь — по расположению элемента
        if (r.cssPath == null || r.cssPath.isEmpty()) return null;
        Elements els;
        try {
            els = page.doc.select(r.cssPath);
        } catch (RuntimeException e) {
            return null;
        }
        for (Element el : els) {
            int i = 0;
            for (TextScanner.Match o : page.matches) {
                if (o.kind != r.kind || parentOf(page, o) != el) continue;
                if (i++ == r.matchIndex) return o;
            }
        }
        return null;
    }

    // ---------- подпись ----------

    /** Подпись перед значением: текст до него в том же узле, иначе ближайший предыдущий узел с буквами. */
    public static String labelFor(Page page, TextScanner.Match m) {
        String before = page.nodes.get(m.node).getWholeText().substring(0, m.start);
        String n = normalize(before);
        if (!n.isEmpty()) return lastWords(n);
        for (int i = m.node - 1; i >= 0 && i >= m.node - LABEL_LOOKBACK; i--) {
            n = normalize(page.nodes.get(i).getWholeText());
            if (!n.isEmpty()) return lastWords(n);
        }
        return "";
    }

    /** Только буквы, нижний регистр, одиночные пробелы. Цифры выкидываются — они меняются. */
    public static String normalize(String s) {
        StringBuilder b = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetter(c)) {
                if (space && b.length() > 0) b.append(' ');
                space = false;
                b.append(c == 'ё' || c == 'Ё' ? 'е' : Character.toLowerCase(c));
            } else {
                space = true;
            }
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }

    private static String lastWords(String n) {
        String[] w = n.split(" ");
        int from = Math.max(0, w.length - LABEL_WORDS);
        StringBuilder b = new StringBuilder();
        for (int i = from; i < w.length; i++) {
            if (b.length() > 0) b.append(' ');
            b.append(w[i]);
        }
        return b.toString();
    }

    // ---------- путь к элементу ----------

    private static Element parentOf(Page page, TextScanner.Match m) {
        org.jsoup.nodes.Node p = page.nodes.get(m.node).parentNode();
        return p instanceof Element ? (Element) p : null;
    }

    private static int indexInElement(Page page, Element el, TextScanner.Match m) {
        int i = 0;
        for (TextScanner.Match o : page.matches) {
            if (o == m) return i;
            if (o.kind == m.kind && parentOf(page, o) == el) i++;
        }
        return 0;
    }

    public static String cssPath(Element el) {
        List<String> parts = new ArrayList<>();
        for (Element e = el; e != null; e = e.parent()) {
            String tag = e.normalName();
            if (tag.equals("html") || tag.equals("#root")) break;
            if (tag.equals("body")) {
                parts.add(0, "body");
                break;
            }
            String id = e.id();
            if (isStableId(id)) {
                parts.add(0, "#" + id);
                break;
            }
            parts.add(0, tag + ":nth-child(" + (e.elementSiblingIndex() + 1) + ")");
        }
        StringBuilder b = new StringBuilder();
        for (String s : parts) {
            if (b.length() > 0) b.append(" > ");
            b.append(s);
        }
        return b.toString();
    }

    private static boolean isStableId(String id) {
        if (id == null || id.isEmpty() || id.length() > 40) return false;
        for (int i = 0; i < id.length(); i++) {
            char c = id.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '_' || c == '-';
            if (!ok) return false;
        }
        return true;
    }
}
