package ru.asrudoy.moischeta;

import android.content.Context;
import android.text.TextUtils;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import ru.asrudoy.moischeta.core.Account;
import ru.asrudoy.moischeta.core.SimpleDate;

/** Карточка кабинета: цветная шапка с названием, баланс, срок, состояние. */
final class Cards {

    private Cards() {
    }

    /** forSaver — без подсказок про настройку, только самое нужное. */
    static LinearLayout card(Context ctx, Account a, SimpleDate today, boolean forSaver, float scale) {
        LinearLayout c = new LinearLayout(ctx);
        c.setOrientation(LinearLayout.VERTICAL);
        int ring = Ui.px(ctx, 3); // место для рамки фокуса
        c.setPadding(ring, ring, ring, ring);
        c.setTag(a.id);
        int bg = Ui.levelColor(a.level(today));
        c.setBackground(forSaver ? Ui.rounded(ctx, bg, 14, 0) : Ui.focusable(ctx, bg, bg, 14));

        TextView head = Ui.bold(Ui.text(ctx, a.displayName(), 20 * scale, 0xFFFFFFFF));
        int hp = Ui.px(ctx, 14 * scale);
        head.setPadding(hp, Ui.px(ctx, 9 * scale), hp, Ui.px(ctx, 9 * scale));
        head.setSingleLine(true);
        head.setEllipsize(TextUtils.TruncateAt.END);
        head.setBackground(Ui.topRounded(ctx, Ui.headerColor(a), 12));
        c.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout body = new LinearLayout(ctx);
        body.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.px(ctx, 14 * scale);
        body.setPadding(p, Ui.px(ctx, 8 * scale), p, p);
        c.addView(body, new LinearLayout.LayoutParams(-1, -2));

        String big = a.balance != null ? Ui.money(a.balance) : a.hasRules() ? "—" : "не настроено";
        TextView bal = Ui.bold(Ui.text(ctx, big, (a.balance != null ? 40 : 26) * scale, Ui.TEXT));
        body.addView(bal, Ui.lp(-2, -2, Ui.px(ctx, 4)));

        String until = Ui.untilLine(a, today);
        if (!until.isEmpty()) body.addView(Ui.text(ctx, until, 19 * scale, Ui.TEXT), Ui.lp(-2, -2, Ui.px(ctx, 2)));

        String status;
        if (Refresher.isRefreshing(a.id)) {
            status = "обновление…";
        } else if (!a.hasRules()) {
            status = forSaver ? "" : "Нажмите, чтобы указать, где на странице баланс";
        } else if (a.error != null) {
            status = "⚠ " + a.error + (a.updatedAt > 0 ? "\nне обновлялось с " + Ui.time(a.updatedAt) : "");
        } else if (a.updatedAt > 0 && !forSaver) {
            status = "обновлено " + Ui.time(a.updatedAt);
        } else {
            status = "";
        }
        if (!status.isEmpty()) {
            TextView st = Ui.text(ctx, status, 14 * scale, a.error != null ? Ui.ACCENT : Ui.MUTED);
            st.setMaxLines(forSaver ? 2 : 4);
            st.setEllipsize(TextUtils.TruncateAt.END);
            body.addView(st, Ui.lp(-2, -2, Ui.px(ctx, 8)));
        }
        return c;
    }

    /** Карточки сеткой по cols в ряд. */
    static void grid(Context ctx, LinearLayout list, java.util.List<Account> accounts, int cols, boolean forSaver,
                     float scale, CardHook hook) {
        SimpleDate today = SimpleDate.today();
        LinearLayout row = null;
        int gap = Ui.px(ctx, 12 * scale);
        for (int i = 0; i < accounts.size(); i++) {
            if (i % cols == 0) {
                row = new LinearLayout(ctx);
                row.setOrientation(LinearLayout.HORIZONTAL);
                list.addView(row, Ui.lp(-1, -2, i == 0 ? 0 : gap));
            }
            LinearLayout card = card(ctx, accounts.get(i), today, forSaver, scale);
            if (hook != null) hook.made(card, accounts.get(i));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -1, 1);
            if (i % cols > 0) cp.leftMargin = gap;
            row.addView(card, cp);
        }
        // пустые места в последнем ряду, чтобы карточки были одной ширины
        if (row != null) {
            for (int k = accounts.size() % cols; k > 0 && k < cols; k++) {
                // высота MATCH_PARENT, как у карточек: иначе LinearLayout берёт высоту ряда по пустышке
                // и одиночная карточка сжимается в полоску
                LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(0, -1, 1);
                sp.leftMargin = gap;
                row.addView(new View(ctx), sp);
            }
        }
    }

    interface CardHook {
        void made(LinearLayout card, Account a);
    }
}
