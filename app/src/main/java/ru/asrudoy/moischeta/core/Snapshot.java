package ru.asrudoy.moischeta.core;

import org.jsoup.nodes.Attribute;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Снимок страницы кабинета для выбора значения «пальцем»: все числа и даты подсвечены и кликабельны,
 * скрипты сайта убраны. По нажатию вызывается MS.pick(номер) — номер в Extractor.Page.matches.
 */
public final class Snapshot {

    private Snapshot() {
    }

    public static String build(Extractor.Page page) {
        Document doc = page.doc.clone();
        Set<String> frames = new LinkedHashSet<>();
        for (Element f : doc.select("frame[src], iframe[src]")) {
            String u = f.absUrl("src");
            if (u.startsWith("http")) frames.add(u);
        }

        Element body = doc.body();
        if (body == null || body.normalName().equals("frameset")) {
            return framesOnly(frames);
        }

        // подсветка — до удаления чего-либо, чтобы порядок узлов совпал с исходной страницей
        List<TextNode> nodes = TextScanner.textNodes(body);
        if (nodes.size() == page.nodes.size()) {
            List<TextScanner.Match> ms = page.matches;
            int i = 0;
            while (i < ms.size()) {
                int node = ms.get(i).node;
                int j = i;
                while (j < ms.size() && ms.get(j).node == node) j++;
                wrap(nodes.get(node), ms, i, j);
                i = j;
            }
        }

        doc.select("script, noscript, iframe, frame, object, embed, base, meta[http-equiv]").remove();
        for (Element e : doc.getAllElements()) {
            List<String> drop = new ArrayList<>();
            for (Attribute a : e.attributes()) {
                String k = a.getKey().toLowerCase(java.util.Locale.ROOT);
                if (k.startsWith("on")) drop.add(a.getKey());
            }
            for (String k : drop) e.removeAttr(k);
            if (e.attr("href").trim().toLowerCase(java.util.Locale.ROOT).startsWith("javascript:")) e.removeAttr("href");
            if (e.normalName().equals("form")) e.attr("onsubmit", "return false");
            if (e.normalName().equals("a")) e.removeAttr("target");
        }

        if (!frames.isEmpty()) body.prependChild(framesBar(frames));
        // ссылки, картинки и стили сайта — относительно его адреса (и в WebView, и во фрейме на телефоне)
        doc.head().prependElement("base").attr("href", page.url);
        doc.head().appendElement("meta").attr("name", "viewport").attr("content", "width=device-width, initial-scale=1");
        doc.head().appendElement("style").appendChild(new org.jsoup.nodes.DataNode(STYLE));
        body.appendElement("script").appendChild(new org.jsoup.nodes.DataNode(SCRIPT));
        doc.outputSettings().prettyPrint(false);
        return doc.outerHtml();
    }

    private static void wrap(TextNode tn, List<TextScanner.Match> ms, int from, int to) {
        String s = tn.getWholeText();
        int pos = 0;
        List<Node> parts = new ArrayList<>();
        for (int k = from; k < to; k++) {
            TextScanner.Match m = ms.get(k);
            if (m.start > pos) parts.add(new TextNode(s.substring(pos, m.start)));
            Element span = new Element("span")
                    .addClass("ms-pick")
                    .addClass(m.kind == TextScanner.DATE ? "ms-date" : "ms-num")
                    .attr("data-ms", String.valueOf(k))
                    .attr("tabindex", "0");
            span.appendChild(new TextNode(m.text));
            parts.add(span);
            pos = m.end;
        }
        if (pos < s.length()) parts.add(new TextNode(s.substring(pos)));
        for (Node n : parts) tn.before(n);
        tn.remove();
    }

    private static Element framesBar(Set<String> frames) {
        Element div = new Element("div").addClass("ms-frames");
        div.appendElement("b").text("Встроенные страницы (данные могут быть там):");
        for (String u : frames) {
            div.appendElement("br");
            div.appendElement("a").attr("href", u).text(u);
        }
        return div;
    }

    private static String framesOnly(Set<String> frames) {
        Document d = Document.createShell("");
        d.head().appendElement("meta").attr("name", "viewport").attr("content", "width=device-width, initial-scale=1");
        d.head().appendElement("style").appendChild(new org.jsoup.nodes.DataNode(STYLE));
        if (frames.isEmpty()) {
            d.body().appendElement("p").text("На странице нет текста. Возможно, сайт строит её скриптом.");
        } else {
            d.body().appendChild(framesBar(frames));
        }
        return d.outerHtml();
    }

    private static final String STYLE =
            ".ms-pick{background:#ffe066!important;color:#000!important;border-radius:3px;"
                    + "box-shadow:0 0 0 2px #f08c00;padding:0 2px;cursor:pointer}"
                    + ".ms-pick.ms-date{background:#a5d8ff!important;box-shadow:0 0 0 2px #1c7ed6}"
                    + ".ms-pick:focus{outline:3px solid #e03131}"
                    + ".ms-frames{background:#fff3bf;color:#000;padding:10px;margin:6px;border:2px solid #f08c00;"
                    + "font:16px sans-serif;word-break:break-all}";

    // Работает и на старых WebView (без closest). В приложении нажатие уходит в MS.pick (WebView),
    // в браузере телефона (снимок во фрейме страницы настройки ТВ) — в parent.msPick / parent.msNav.
    private static final String SCRIPT =
            "(function(){function up(t,cls,tag){while(t&&t.nodeType===1){"
                    + "if(cls&&t.className&&(' '+t.className+' ').indexOf(' '+cls+' ')>=0)return t;"
                    + "if(tag&&t.tagName===tag&&t.getAttribute('href'))return t;t=t.parentNode;}return null;}"
                    + "function pick(i){if(window.MS)MS.pick(i);else if(window.parent&&parent.msPick)parent.msPick(i);}"
                    + "function go(t,e){var p=up(t,'ms-pick',null);if(p){e.preventDefault();e.stopPropagation();"
                    + "pick(p.getAttribute('data-ms'));return;}"
                    + "if(!window.MS&&window.parent&&parent.msNav){var a=up(t,null,'A');"
                    + "if(a){e.preventDefault();e.stopPropagation();parent.msNav(a.href);}}}"
                    + "document.addEventListener('click',function(e){go(e.target,e);},true);"
                    + "document.addEventListener('keydown',function(e){if(e.keyCode===13||e.keyCode===23)"
                    + "go(document.activeElement,e);},true);})();";
}
