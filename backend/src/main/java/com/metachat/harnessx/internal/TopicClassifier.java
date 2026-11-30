package com.metachat.harnessx.internal;

import com.metachat.harnessx.api.TopicFilter;
import com.metachat.shared.MetachatProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Классификатор темы на Lite-модели (§13): дёшево, семантика лучше правил; кэш решений. */
@Component
@RequiredArgsConstructor
@Slf4j
public class TopicClassifier implements TopicFilter {

    private static final String SYSTEM_PROMPT = """
            Ты фильтр темы корпоративного чата ИТ-архитекторов.
            Определи, относится ли запрос к ИТ-архитектуре, проектированию систем,
            инфраструктуре, интеграциям, технологиям или сопутствующей инженерной документации.
            Ответь ровно одним словом: YES или NO.""";
    private static final int CACHE_LIMIT = 10_000;

    private final MetachatProperties props;
    private final GigaChatClient client;
    private final Map<String, Boolean> cache = new ConcurrentHashMap<>();

    @Override
    public boolean isOnTopic(String message) {
        if (!props.gigachat().classifierEnabled()) {
            return true;
        }
        String key = message.strip().toLowerCase();
        Boolean cached = cache.get(key);
        if (cached != null) {
            return cached;
        }
        boolean result;
        try {
            String answer = client.complete(props.gigachat().classifierModel(), SYSTEM_PROMPT, message);
            result = answer.strip().toUpperCase().startsWith("YES");
            if (cache.size() >= CACHE_LIMIT) {
                cache.clear();
            }
            cache.put(key, result);
        } catch (Exception e) {
            log.warn("topic_classifier_failed fallback=allow error={}", e.getMessage());
            // fail-open: классификатор не должен ронять продукт. Но НЕ кэшируем fallback —
            // иначе офф-топик, пришедший во время сбоя, навсегда разрешён из кэша.
            result = true;
        }
        return result;
    }
}