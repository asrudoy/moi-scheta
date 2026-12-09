package ru.asrudoy.moischeta.core;

/** Цвета шапок карточек (общие для приложения и веб-настройки). */
public final class Palette {
    public static final String[] NAMES = {
            "Синий", "Бирюзовый", "Зелёный", "Оливковый", "Оранжевый",
            "Красный", "Малиновый", "Фиолетовый", "Индиго", "Серый"};
    /** 0xRRGGBB */
    public static final int[] RGB = {
            0x1971C2, 0x0C8599, 0x2F9E44, 0x748C1A, 0xE8590C,
            0xC92A2A, 0xC2255C, 0x8436B3, 0x4253C7, 0x5A626E};

    private Palette() {
    }

    /** Выбранный цвет или автоматический (стабильный для кабинета). */
    public static int rgb(Account a) {
        if (a.color >= 0 && a.color < RGB.length) return RGB[a.color];
        return RGB[(a.id.hashCode() & 0x7fffffff) % RGB.length];
    }

    public static String hex(int rgb) {
        return String.format("#%06X", rgb & 0xFFFFFF);
    }
}
