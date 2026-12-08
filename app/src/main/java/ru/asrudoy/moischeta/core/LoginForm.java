package ru.asrudoy.moischeta.core;

import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Автоматический поиск формы входа на странице и сборка запроса с логином и паролем. */
public final class LoginForm {

    public final String action;
    public final boolean post;
    public final String charset;
    /** Пары имя/значение без логина и пароля (скрытые поля, токены, кнопка). */
    final List<String[]> fields = new ArrayList<>();
    String loginName;
    String passwordName;

    private LoginForm(String action, boolean post, String charset) {
        this.action = action;
        this.post = post;
        this.charset = charset;
    }

    /**
     * Форма входа: одно поле пароля и поле логина рядом. Формы смены пароля (несколько полей пароля,
     * нет логина) формой входа не считаются. null — формы входа на странице нет.
     */
    public static LoginForm find(Document doc) {
        for (Element pass : doc.select("input[type=password]")) {
            Element form = null;
            for (Element p = pass.parent(); p != null; p = p.parent()) {
                if (p.normalName().equals("form")) {
                    form = p;
                    break;
                }
            }
            // Поле пароля вне <form> — пробуем отправить всё на эту же страницу.
            if (form == null) form = doc.body() != null ? doc.body() : doc;
            if (form.select("input[type=password]").size() != 1) continue;
            LoginForm f = build(doc, form, pass);
            if (f.isUsable()) return f;
        }
        return null;
    }

    private static LoginForm build(Document doc, Element form, Element pass) {
        String action = form.normalName().equals("form") ? form.absUrl("action") : "";
        if (action.isEmpty()) action = doc.location();
        // по стандарту HTML форма без method отправляется GET; поле пароля вне формы — шлём POST
        boolean post = !form.normalName().equals("form") || form.attr("method").equalsIgnoreCase("post");
        LoginForm f = new LoginForm(action, post, doc.charset().name());
        f.passwordName = pass.attr("name");

        Elements inputs = form.select("input, select, textarea, button");
        Element loginField = null;
        boolean afterPassword = false;
        Element firstAfter = null;
        boolean submitTaken = false;
        List<Element> texts = new ArrayList<>();
        for (Element in : inputs) {
            if (in == pass) {
                afterPassword = true;
                continue;
            }
            String tag = in.normalName();
            String type = in.attr("type").toLowerCase(Locale.ROOT);
            String name = in.attr("name");
            if (tag.equals("input") && isTextLike(type)) {
                if (in.attr("name").isEmpty()) continue;
                texts.add(in);
                if (!afterPassword) loginField = in;
                else if (firstAfter == null) firstAfter = in;
                continue;
            }
            if (name.isEmpty() || in.hasAttr("disabled")) continue;
            if (tag.equals("input")) {
                switch (type) {
                    case "password":
                        break; // второе поле пароля (подтверждение) — не трогаем
                    case "checkbox":
                    case "radio":
                        if (in.hasAttr("checked")) f.fields.add(new String[]{name, in.hasAttr("value") ? in.val() : "on"});
                        break;
                    case "submit":
                    case "image":
                        if (!submitTaken) {
                            f.fields.add(new String[]{name, in.val()});
                            submitTaken = true;
                        }
                        break;
                    case "button":
                    case "reset":
                    case "file":
                        break;
                    default: // hidden и прочие
                        f.fields.add(new String[]{name, in.val()});
                }
            } else if (tag.equals("button")) {
                String bt = type.isEmpty() ? "submit" : type;
                if (bt.equals("submit") && !submitTaken) {
                    f.fields.add(new String[]{name, in.val()});
                    submitTaken = true;
                }
            } else if (tag.equals("select")) {
                Element opt = in.selectFirst("option[selected]");
                if (opt == null) opt = in.selectFirst("option");
                if (opt != null) f.fields.add(new String[]{name, opt.hasAttr("value") ? opt.attr("value") : opt.text()});
            } else if (tag.equals("textarea")) {
                f.fields.add(new String[]{name, in.text()});
            }
        }
        if (loginField == null) loginField = firstAfter;
        f.loginName = loginField == null ? "" : loginField.attr("name");
        for (Element t : texts) if (t != loginField) f.fields.add(new String[]{t.attr("name"), t.val()});
        return f;
    }

    private static boolean isTextLike(String type) {
        return type.isEmpty() || type.equals("text") || type.equals("email") || type.equals("tel")
                || type.equals("number");
    }

    public boolean isUsable() {
        return !passwordName.isEmpty() && !loginName.isEmpty();
    }

    /** Тело запроса (или строка параметров для GET). */
    public String encode(String login, String password) {
        StringBuilder b = new StringBuilder();
        add(b, loginName, login);
        add(b, passwordName, password);
        for (String[] kv : fields) add(b, kv[0], kv[1]);
        return b.toString();
    }

    private void add(StringBuilder b, String name, String value) {
        if (name == null || name.isEmpty()) return;
        if (b.length() > 0) b.append('&');
        b.append(enc(name)).append('=').append(enc(value == null ? "" : value));
    }

    private String enc(String s) {
        try {
            return URLEncoder.encode(s, charset);
        } catch (UnsupportedEncodingException | RuntimeException e) {
            try {
                return URLEncoder.encode(s, "UTF-8");
            } catch (UnsupportedEncodingException ex) {
                return s;
            }
        }
    }
}
