package ru.asrudoy.moischeta;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.SimpleDate;
import ru.asrudoy.moischeta.core.ValueRule;

/** Хранение кабинетов на устройстве (JSON в SharedPreferences, пароли зашифрованы). */
final class Store {

    private static final String KEY = "accounts";
    private final SharedPreferences sp;

    private static Store instance;

    /** Один объект на приложение — чтобы обновление и приём кабинетов не затирали изменения друг друга. */
    static synchronized Store get(Context c) {
        if (instance == null) instance = new Store(c.getApplicationContext());
        return instance;
    }

    private Store(Context c) {
        sp = c.getSharedPreferences("moischeta", Context.MODE_PRIVATE);
    }

    synchronized List<Account> load() {
        List<Account> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) out.add(fromJson(arr.getJSONObject(i)));
        } catch (JSONException ignored) {
        }
        Collections.sort(out, (a, b) -> a.order != b.order ? Integer.compare(a.order, b.order)
                : a.displayName().compareToIgnoreCase(b.displayName()));
        return out;
    }

    synchronized Account get(String id) {
        for (Account a : load()) if (a.id.equals(id)) return a;
        return null;
    }

    synchronized void save(List<Account> list) {
        JSONArray arr = new JSONArray();
        try {
            for (Account a : list) arr.put(toJson(a));
        } catch (JSONException ignored) {
        }
        sp.edit().putString(KEY, arr.toString()).commit();
    }

    /** Добавить или заменить кабинет целиком (настройки + состояние). */
    synchronized void put(Account a) {
        List<Account> list = load();
        boolean found = false;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id.equals(a.id)) {
                list.set(i, a);
                found = true;
            }
        }
        if (!found) list.add(a);
        save(list);
    }

    /** Следующий номер порядка для нового кабинета. */
    synchronized int nextOrder() {
        int max = 0;
        for (Account a : load()) max = Math.max(max, a.order);
        return max + 1;
    }

    synchronized void clear() {
        sp.edit().remove(KEY).commit();
    }

    synchronized void remove(String id) {
        List<Account> list = load();
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).id.equals(id)) list.remove(i);
        save(list);
    }

    /** Записать только результат обновления, не трогая настройки (их могли изменить за это время). */
    synchronized void putState(Account s) {
        List<Account> list = load();
        for (Account a : list) {
            if (!a.id.equals(s.id)) continue;
            // пока шло обновление, адрес/пароль/правила изменили — результат уже не про этот кабинет
            if (!a.sameSource(s)) continue;
            a.balance = s.balance;
            a.until = s.until;
            a.untilEstimated = s.untilEstimated;
            a.untilSource = s.untilSource;
            a.updatedAt = s.updatedAt;
            a.attemptAt = s.attemptAt;
            a.error = s.error;
            a.errorKind = s.errorKind;
            a.failCount = s.failCount;
            a.cookies = s.cookies;
            a.lastFee = s.lastFee;
            a.pendingFee = s.pendingFee;
            a.pendingFeeAt = s.pendingFeeAt;
            a.history = s.history;
        }
        save(list);
    }

    // ---------- JSON ----------

    static JSONObject toJson(Account a) throws JSONException {
        return toJson(a, false);
    }

    /** forTransfer — пароль открытым текстом (при передаче весь пакет шифруется кодом). */
    static JSONObject toJson(Account a, boolean forTransfer) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", a.id);
        o.put("name", a.name);
        o.put("url", a.url);
        o.put("login", a.login);
        if (forTransfer) o.put("password", a.password);
        else o.put("pass", Crypto.encrypt(a.password));
        o.put("feeManual", a.feeManual);
        o.put("chargeDay", a.chargeDay);
        o.put("warnDays", a.warnDays);
        o.put("order", a.order);
        o.put("color", a.color);
        for (int r = 0; r < 4; r++) {
            ValueRule v = a.rule(r);
            if (v != null) o.put("rule" + r, ruleJson(v));
        }
        if (a.balance != null) o.put("balance", a.balance);
        if (a.until != null) o.put("until", a.until.toKey());
        o.put("untilEst", a.untilEstimated);
        o.put("updatedAt", a.updatedAt);
        o.put("attemptAt", a.attemptAt);
        if (a.error != null) o.put("error", a.error);
        if (a.errorKind != null) o.put("errorKind", a.errorKind);
        o.put("failCount", a.failCount);
        o.put("untilSource", a.untilSource);
        o.put("lastFee", a.lastFee);
        o.put("pendingFee", a.pendingFee);
        o.put("pendingFeeAt", a.pendingFeeAt);
        // сессия сайта — только на этом устройстве и зашифрованной
        if (!forTransfer && a.cookies != null && !a.cookies.isEmpty()) o.put("cookies", Crypto.encrypt(a.cookies));
        JSONArray h = new JSONArray();
        for (double[] p : a.history) {
            JSONArray pt = new JSONArray();
            pt.put((long) p[0]);
            pt.put(p[1]);
            h.put(pt);
        }
        o.put("history", h);
        return o;
    }

    static Account fromJson(JSONObject o) {
        Account a = new Account();
        a.id = o.optString("id", a.id);
        a.name = o.optString("name");
        a.url = o.optString("url");
        a.login = o.optString("login");
        a.password = o.has("password") ? o.optString("password") : Crypto.decrypt(o.optString("pass"));
        a.feeManual = o.optDouble("feeManual", 0);
        a.chargeDay = o.optInt("chargeDay", 0);
        a.warnDays = o.optInt("warnDays", 5);
        a.order = o.optInt("order", 0);
        a.color = o.optInt("color", -1);
        for (int r = 0; r < 4; r++) {
            JSONObject j = o.optJSONObject("rule" + r);
            if (j != null) a.setRule(r, rule(j));
        }
        a.balance = o.has("balance") ? o.optDouble("balance") : null;
        a.until = SimpleDate.fromKey(o.optInt("until", 0));
        a.untilEstimated = o.optBoolean("untilEst");
        a.updatedAt = o.optLong("updatedAt");
        a.attemptAt = o.optLong("attemptAt");
        a.error = o.has("error") ? o.optString("error") : null;
        a.errorKind = o.has("errorKind") ? o.optString("errorKind") : null;
        a.failCount = o.optInt("failCount", 0);
        a.untilSource = o.optInt("untilSource", a.untilEstimated ? Account.SOURCE_FEE : Account.SOURCE_SITE);
        a.lastFee = o.optDouble("lastFee", 0);
        a.pendingFee = o.optDouble("pendingFee", 0);
        a.pendingFeeAt = o.optLong("pendingFeeAt", 0);
        a.cookies = o.has("cookies") ? Crypto.decrypt(o.optString("cookies")) : "";
        JSONArray h = o.optJSONArray("history");
        if (h != null) {
            for (int i = 0; i < h.length(); i++) {
                JSONArray pt = h.optJSONArray(i);
                if (pt != null && pt.length() == 2) a.history.add(new double[]{pt.optLong(0), pt.optDouble(1)});
            }
        }
        return a;
    }

    private static JSONObject ruleJson(ValueRule r) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("kind", r.kind);
        o.put("page", r.pageUrl);
        o.put("label", r.label);
        o.put("labelIndex", r.labelIndex);
        o.put("css", r.cssPath);
        o.put("matchIndex", r.matchIndex);
        o.put("sample", r.sample);
        return o;
    }

    private static ValueRule rule(JSONObject o) {
        ValueRule r = new ValueRule();
        r.kind = o.optInt("kind");
        r.pageUrl = o.optString("page");
        r.label = o.optString("label");
        r.labelIndex = o.optInt("labelIndex");
        r.cssPath = o.optString("css");
        r.matchIndex = o.optInt("matchIndex");
        r.sample = o.optString("sample");
        return r;
    }
}
