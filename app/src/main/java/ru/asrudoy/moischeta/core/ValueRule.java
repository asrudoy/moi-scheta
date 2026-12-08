package ru.asrudoy.moischeta.core;

/**
 * Как найти значение на странице кабинета. Сохраняется при выборе «пальцем».
 * Сначала ищем по подписи рядом (устойчиво к изменениям вёрстки), затем по пути к элементу.
 */
public final class ValueRule {
    /** TextScanner.NUMBER или TextScanner.DATE */
    public int kind;
    /** Страница, на которой лежит значение. */
    public String pageUrl;
    /** Нормализованная подпись перед значением, например «текущий баланс руб». Может быть пустой. */
    public String label = "";
    /** Какое по счёту значение с этой подписью (если подпись повторяется). */
    public int labelIndex;
    /** Запасной вариант: путь к родительскому элементу. */
    public String cssPath = "";
    /** Какое по счёту значение этого вида внутри текстового узла. */
    public int matchIndex;
    /** Текст значения в момент выбора — для показа пользователю. */
    public String sample = "";

    public ValueRule copy() {
        ValueRule r = new ValueRule();
        r.kind = kind;
        r.pageUrl = pageUrl;
        r.label = label;
        r.labelIndex = labelIndex;
        r.cssPath = cssPath;
        r.matchIndex = matchIndex;
        r.sample = sample;
        return r;
    }
}
