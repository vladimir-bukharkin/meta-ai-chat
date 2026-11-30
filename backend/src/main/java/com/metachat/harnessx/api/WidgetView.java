package com.metachat.harnessx.api;

/** Типизированный блок ответа (§5.4). Anchor — символьные offsets в накопленном тексте. */
public record WidgetView(String id, String type, String renderer, Object payload, Anchor anchor) {

    public record Anchor(int start, int end) {}
}