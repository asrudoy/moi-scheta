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
        main.post(tick);
        main.post(refresh);
        main.postDelayed(drift, DRIFT_MS);
        post(this::renderCards);
    }

    void stop() {
        running = false;
        Refresher.unlisten(onChange);
        main.removeCallbacks(tick);
        main.removeCallbacks(drift);
        main.removeCallbacks(refresh);
    }

    private void renderCards() {
        List<Account> list = Store.get(getContext()).load();
        if (getWidth() == 0 || getHeight() == 0) {
            post(this::renderCards); // ещё нет размеров экрана
            return;
        }
        if (list.isEmpty()) {
            cards.removeAllViews();
            TextView t = Ui.text(getContext(), "Кабинеты не настроены", 20 * scale, Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            cards.addView(t);
            fit();
            return;
        }
        // Пробуем разное число колонок и берём то, при котором всё помещается крупнее всего.
        int n = list.size();
        int maxCols = !wide ? Math.min(2, n) : Math.min(4, n);
        int bestCols = 1;
        float bestScale = -1;
        for (int cols = 1; cols <= maxCols; cols++) {
            if (wide && n > 1 && cols == 1) continue; // на ТВ одна колонка — слишком узко и длинно
            build(list, cols);
            float s = fit();
            if (s > bestScale + 0.02f) {
                bestScale = s;
                bestCols = cols;
            }
        }
        build(list, bestCols);
        fit();
        moveSomewhere(false);
    }

    private void build(List<Account> list, int cols) {
        cards.removeAllViews();
        // в три-четыре колонки — мельче, чтобы суммы помещались в ширину карточки
        float s = cols >= 4 ? scale * 0.62f : cols == 3 ? scale * 0.76f : scale;
        Cards.grid(getContext(), cards, list, cols, true, s, null);
    }

    /**
     * Уменьшить всё содержимое (часы + карточки), если оно не помещается на экран. Возвращает масштаб.
     * Содержимое измеряется без ограничения по высоте, а затем сжимается целиком, без обрезки.
     */
    private float fit() {
        int w = content.getLayoutParams().width;
        content.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
        int h = content.getMeasuredHeight();
        LayoutParams lp = (LayoutParams) content.getLayoutParams();
        if (lp.height != h) {
            lp.height = h;
            content.setLayoutParams(lp);
        }
        float s = Math.min(1f, Math.min(getHeight() * 0.94f / Math.max(1, h), getWidth() * 0.96f / Math.max(1, w)));
        content.setPivotX(w / 2f);
        content.setPivotY(h / 2f);
        content.setScaleX(s);
        content.setScaleY(s);
        fitScale = s;
        return s;
    }

    private float fitScale = 1f;

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (running && w > 0 && h > 0) post(this::renderCards);
    }

    /** Случайное положение в пределах свободного места (с учётом уменьшения). */
    private void moveSomewhere(boolean animate) {
        LayoutParams lp = (LayoutParams) content.getLayoutParams();
        int freeX = Math.max(0, (int) (getWidth() - lp.width * fitScale));
        int freeY = Math.max(0, (int) (getHeight() - Math.max(0, lp.height) * fitScale));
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
