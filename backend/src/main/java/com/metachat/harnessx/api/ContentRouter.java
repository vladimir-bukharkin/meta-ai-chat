package com.metachat.harnessx.api;

import java.util.List;

/**
 * Типизация контента ответа (J10, §5.4): гибрид A+D.
 * Сессия инкрементально парсит fenced-протокол по мере поступления token-дельт;
 * невалидные блоки → fallback code/markdown (ничего не теряется).
 */
public interface ContentRouter {

    Session newSession();

    interface Session {
        /** Новые закрытые виджеты после очередной дельты текста. */
        List<WidgetView> onText(String delta);

        /** Финализация: незакрытые блоки остаются текстом (fallback). */
        List<WidgetView> finish();
    }
}