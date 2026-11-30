package com.metachat.harnessx.api;

/** Фильтр темы (F5): отсечение офф-топика до дорогого вызова Max (§11.4 J11). */
public interface TopicFilter {

    boolean isOnTopic(String message);
}