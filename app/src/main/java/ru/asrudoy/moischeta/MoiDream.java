package ru.asrudoy.moischeta;

import android.service.dreams.DreamService;

/** Системная заставка телевизора/телефона: то же содержимое, что и заставка в приложении. */
public class MoiDream extends DreamService {

    private SaverView saver;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false); // любая кнопка закрывает заставку
        setFullscreen(true);
        setScreenBright(true);
        saver = new SaverView(this);
        setContentView(saver);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (saver != null) saver.start();
    }

    @Override
    public void onDreamingStopped() {
        super.onDreamingStopped();
        if (saver != null) saver.stop();
    }

    @Override
    public void onDetachedFromWindow() {
        if (saver != null) saver.stop();
        super.onDetachedFromWindow();
    }
}
