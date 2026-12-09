package ru.asrudoy.moischeta;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Заставка внутри приложения. Любая кнопка или касание — выход.
 * Экран держится включённым не дольше нескольких часов: потом телевизор может уснуть сам,
 * чтобы заставка не светила всю ночь.
 */
public class ScreensaverActivity extends Activity {

    private static final long KEEP_ON_MS = 4 * 60 * 60 * 1000L;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SaverView saver;
    private final Runnable releaseScreen =
            () -> getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        saver = new SaverView(this);
        setContentView(saver);
        hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        saver.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
        saver.start();
        main.postDelayed(releaseScreen, KEEP_ON_MS);
    }

    @Override
    protected void onPause() {
        super.onPause();
        saver.stop();
        main.removeCallbacks(releaseScreen);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (e.getAction() == KeyEvent.ACTION_UP) finish();
        return true;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) finish();
        return true;
    }
}
