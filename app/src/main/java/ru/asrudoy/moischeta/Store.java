package ru.asrudoy.moischeta;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.SimpleDate;
import ru.asrudoy.moischeta.core.ValueRule;

/** Хранение кабинетов на устройстве (JSON в SharedPreferences, пароли зашифрованы). */
final class Store {

    private static final String KEY = "accounts";
    private final SharedPreferences sp;

    Store(Context c) {
        sp = c.getSharedPreferences("moischeta", Context.MODE_PRIVATE);
    }

    synchronized List<Account> load() {
        List<Account> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(sp.getString(KEY, "[]"));
            for (int i = 0; i < arr.length(); i++) out.add(fromJson(arr.getJSONObject(i)));
        } catch (JSONException ignored) {
        }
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
        sp.edit().putString(KEY, arr.toString()).apply();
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
            a.balance = s.balance;
            a.until = s.until;
            a.untilEstimated = s.untilEstimated;
            a.updatedAt = s.updatedAt;
            a.attemptAt = s.attemptAt;
            a.error = s.error;
        }
        save(list);
    }

    // ---------- JSON ----------

    private static JSONObject toJson(Account a) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", a.id);
        o.put("name", a.name);
        o.put("url", a.url);
        o.put("login", a.login);
        o.put("pass", Crypto.encrypt(a.password));
        o.put("feeManual", a.feeManual);
        o.put("chargeDay", a.chargeDay);
        o.put("warnDays", a.warnDays);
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
        return o;
    }

    private static Account fromJson(JSONObject o) {
        Account a = new Account();
        a.id = o.optString("id", a.id);
        a.name = o.optString("name");
        a.url = o.optString("url");
        a.login = o.optString("login");
        a.password = Crypto.decrypt(o.optString("pass"));
        a.feeManual = o.optDouble("feeManual", 0);
        a.chargeDay = o.optInt("chargeDay", 0);
        a.warnDays = o.optInt("warnDays", 5);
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
