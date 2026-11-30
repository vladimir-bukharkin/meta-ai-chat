package com.metachat.harnessx.api;

import com.metachat.shared.DialogId;

import java.util.List;

/** Реестр скиллов (§6.2): загрузка, версии, назначение и материализация в workspace runtime. */
public interface Skills {

    SkillView upload(String name, String description, String taskType, String content);

    List<SkillView> list();

    void delete(String name);

    /** Кладёт SKILL.md выбранных скиллов в workspace диалога; возвращает sources для запроса. */
    List<String> materialize(DialogId dialogId, String taskType);

    record SkillView(String name, String description, String taskType, int version, String content) {}
}