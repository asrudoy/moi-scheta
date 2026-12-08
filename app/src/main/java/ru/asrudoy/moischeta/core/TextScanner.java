package ru.asrudoy.moischeta.core;

import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Находит на странице все числа и даты. Один и тот же обход используется и при выборе значения
 * «пальцем», и при каждом обновлении — поэтому правило, построенное по снимку, находит то же место.
 */
public final class TextScanner {

    public static final int NUMBER = 1;
    public static final int DATE = 2;

    /** Найденное значение: номер текстового узла и позиция внутри него. */
    public static final class Match {
        public final int node;
        public final int start, end;
        public final int kind;
        public final String text;
        /** Номер среди значений того же вида внутри этого узла. */
        public int indexInNode;

        Match(int node, int start, int end, int kind, String text) {
            this.node = node;
            this.start = start;
            this.end = end;
            this.kind = kind;
            this.text = text;
        }
    }

    private static final String MONTHS =
            "января|февраля|марта|апреля|мая|июня|июля|августа|сентября|октября|ноября|декабря";

    private static final Pattern DATE_NUM = Pattern.compile(
            "(?<![\\d.])(\\d{1,2})([.\\-/])(\\d{1,2})\\2(\\d{4}|\\d{2})(?![\\d])");
    private static final Pattern DATE_ISO = Pattern.compile(
            "(?<![\\d.])(\\d{4})-(\\d{2})-(\\d{2})(?!\\d)");
    private static final Pattern DATE_WORDS = Pattern.compile(
            "(?<![\\d.])(\\d{1,2})\\s+(" + MONTHS + ")(?:\\s+(\\d{4}))?",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern TIME = Pattern.compile("(?<!\\d)\\d{1,2}:\\d{2}(?::\\d{2})?(?!\\d)");
    private static final Pattern NUMBER_RE = Pattern.compile(
            "(?<![\\d.,])[-−–]?(?:\\d{1,3}(?:[   ]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d+)?)(?![\\d])");

    private TextScanner() {
    }

    /** Все текстовые узлы видимой части страницы, в порядке документа. */
    public static List<TextNode> textNodes(Element root) {
        final List<TextNode> out = new ArrayList<>();
        if (root == null) return out;
        NodeTraversor.traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof TextNode && !isHidden(node)) out.add((TextNode) node);
            }

            @Override
            public void tail(Node node, int depth) {
            }
        }, root);
        return out;
    }

    private static boolean isHidden(Node n) {
        for (Node p = n.parentNode(); p != null; p = p.parentNode()) {
            if (p instanceof Element) {
                String t = ((Element) p).normalName();
                if (t.equals("script") || t.equals("style") || t.equals("noscript") || t.equals("textarea")
                        || t.equals("select") || t.equals("option") || t.equals("title") || t.equals("head")) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Все числа и даты во всех узлах. */
    public static List<Match> scan(List<TextNode> nodes) {
        List<Match> all = new ArrayList<>();
        for (int i = 0; i < nodes.size(); i++) all.addAll(scanText(i, nodes.get(i).getWholeText()));
        return all;
    }

    static List<Match> scanText(int nodeIndex, String s) {
        List<Match> res = new ArrayList<>();
        boolean[] used = new boolean[s.length()];
        addAll(res, used, nodeIndex, s, DATE_NUM, DATE, true);
        addAll(res, used, nodeIndex, s, DATE_ISO, DATE, true);
        addAll(res, used, nodeIndex, s, DATE_WORDS, DATE, true);
        addAll(res, used, nodeIndex, s, TIME, 0, false);
        addAll(res, used, nodeIndex, s, NUMBER_RE, NUMBER, true);
        // по порядку в тексте
        Collections.sort(res, (a, b) -> Integer.compare(a.start, b.start));
        int nNum = 0, nDate = 0;
        for (Match m : res) m.indexInNode = m.kind == DATE ? nDate++ : nNum++;
        return res;
    }

    private static void addAll(List<Match> res, boolean[] used, int node, String s, Pattern p, int kind, boolean keep) {
        Matcher m = p.matcher(s);
        while (m.find()) {
            boolean free = true;
            for (int i = m.start(); i < m.end(); i++) if (used[i]) { free = false; break; }
            if (!free) continue;
            if (kind == DATE && parseDate(m.group()) == null) continue;
            for (int i = m.start(); i < m.end(); i++) used[i] = true;
            if (keep) res.add(new Match(node, m.start(), m.end(), kind, m.group()));
        }
    }

    // ---------- разбор значений ----------

    public static Double parseNumber(String s) {
        if (s == null) return null;
        String t = s.trim().replace('−', '-').replace('–', '-')
                .replace(" ", "").replace(" ", "").replace(" ", "").replace(',', '.');
        Matcher m = Pattern.compile("-?\\d+(\\.\\d+)?").matcher(t);
        if (!m.find()) return null;
        try {
            return Double.parseDouble(m.group());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public static SimpleDate parseDate(String s) {
        if (s == null) return null;
        Matcher m = DATE_NUM.matcher(s);
        if (m.find()) {
            int d = Integer.parseInt(m.group(1)), mo = Integer.parseInt(m.group(3));
            int y = Integer.parseInt(m.group(4));
            if (y < 100) y += 2000;
            return SimpleDate.isValid(y, mo, d) ? new SimpleDate(y, mo, d) : null;
        }
        m = DATE_ISO.matcher(s);
        if (m.find()) {
            int y = Integer.parseInt(m.group(1)), mo = Integer.parseInt(m.group(2)), d = Integer.parseInt(m.group(3));
            return SimpleDate.isValid(y, mo, d) ? new SimpleDate(y, mo, d) : null;
        }
        m = DATE_WORDS.matcher(s);
        if (m.find()) {
            int d = Integer.parseInt(m.group(1));
            String name = m.group(2).toLowerCase(Locale.ROOT);
            String[] months = MONTHS.split("\\|");
            int mo = 0;
            for (int i = 0; i < months.length; i++) if (months[i].equals(name)) mo = i + 1;
            int y;
            if (m.group(3) != null) {
                y = Integer.parseInt(m.group(3));
            } else {
                // год не указан — ближайшая такая дата, не раньше месяца назад
                SimpleDate today = SimpleDate.today();
                y = today.year;
                if (SimpleDate.isValid(y, mo, d) && new SimpleDate(y, mo, d).daysUntil(today) > 31) y++;
            }
            return SimpleDate.isValid(y, mo, d) ? new SimpleDate(y, mo, d) : null;
        }
        return null;
    }
}
