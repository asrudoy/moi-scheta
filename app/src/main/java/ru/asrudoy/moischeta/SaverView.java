package ru.asrudoy.moischeta;

import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;
import java.util.Random;

import ru.asrudoy.moischeta.core.Account;

/**
 * Содержимое заставки: крупные часы, дата, погода и карточки кабинетов на чёрном фоне.
 * Раз в минуту всё плавно смещается на случайное расстояние — чтобы на экране ничего не «выжигалось».
 * Используется и в приложении (ScreensaverActivity), и как системная заставка (MoiDream).
 */
final class SaverView extends FrameLayout {

    /** Обновлять кабинеты из заставки, если последняя попытка старше этого. */
    private static final long REFRESH_MS = 3 * 60 * 60 * 1000L;
    private static final long DRIFT_MS = 60 * 1000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Random rnd = new Random();
    private final LinearLayout content;
    private final LinearLayout cards;
    private final Header header;
    private final Runnable onChange = this::renderCards;
    private boolean running;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            header.update();
            WeatherLoader.loadIfStale(getContext(), header::update);
            main.postDelayed(this, 10000);
        }
    };
    private final Runnable drift = new Runnable() {
        @Override
        public void run() {
            moveSomewhere(true);
            main.postDelayed(this, DRIFT_MS);
        }
    };
    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            Refresher.refresh(getContext(), REFRESH_MS);
            main.postDelayed(this, 30 * 60 * 1000L);
        }
    };

    SaverView(Context c) {
        super(c);
        setBackgroundColor(Color.BLACK);
        boolean wide = getResources().getConfiguration().screenWidthDp >= 720;
        float scale = wide ? 1.25f : 0.9f;

        content = new LinearLayout(c);
        content.setOrientation(LinearLayout.VERTICAL);
        header = new Header(c, true, scale * (wide ? 1.2f : 1f));
        content.addView(header.view, new LinearLayout.LayoutParams(-1, -2));
        cards = new LinearLayout(c);
        cards.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = Ui.px(c, 24 * scale);
        content.addView(cards, clp);

        // Содержимое уже экрана: остаётся место, в пределах которого оно «гуляет».
        int w = (int) (getResources().getDisplayMetrics().widthPixels * (wide ? 0.82 : 0.9));
        addView(content, new LayoutParams(w, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        this.scale = scale;
        this.wide = wide;
    }

    private final float scale;
    private final boolean wide;

    void start() {
        if (running) return;
        running = true;
        Refresher.listen(onChange);
        renderCards();
        main.post(tick);
        main.post(refresh);
        main.postDelayed(drift, DRIFT_MS);
        post(() -> moveSomewhere(false));
    }

    void stop() {
        running = false;
        Refresher.unlisten(onChange);
        main.removeCallbacks(tick);
        main.removeCallbacks(drift);
        main.removeCallbacks(refresh);
    }

    private void renderCards() {
        cards.removeAllViews();
        List<Account> list = Store.get(getContext()).load();
        if (list.isEmpty()) {
            TextView t = Ui.text(getContext(), "Кабинеты не настроены", 20 * scale, Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            cards.addView(t);
            return;
        }
        int cols = !wide ? 1 : list.size() <= 2 ? list.size() : list.size() == 4 ? 2 : 3;
        // в три колонки — чуть мельче, чтобы суммы помещались
        Cards.grid(getContext(), cards, list, cols, true, cols >= 3 ? scale * 0.76f : scale, null);
        post(() -> moveSomewhere(false)); // размер мог измениться — не вылезать за край
    }

    /** Случайное положение в пределах свободного места. */
    private void moveSomewhere(boolean animate) {
        int freeX = Math.max(0, getWidth() - content.getWidth());
        int freeY = Math.max(0, getHeight() - content.getHeight());
        float x = freeX == 0 ? 0 : (rnd.nextFloat() - 0.5f) * freeX;
        float y = freeY == 0 ? 0 : (rnd.nextFloat() - 0.5f) * freeY;
        if (animate) {
            content.animate().translationX(x).translationY(y).setDuration(4000).start();
        } else {
            content.setTranslationX(x);
            content.setTranslationY(y);
        }
    }
}
