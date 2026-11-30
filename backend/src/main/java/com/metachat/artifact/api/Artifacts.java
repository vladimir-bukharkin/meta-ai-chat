package com.metachat.artifact.api;

import com.metachat.shared.DialogId;

import java.time.Instant;
import java.util.List;

/** Публичный API модуля artifact (F3): файлы агента, хранение и скачивание. */
public interface Artifacts {

    ArtifactView store(DialogId dialogId, String path, String mime, byte[] content);

    List<ArtifactView> list(DialogId dialogId);

    ArtifactView meta(String artifactId);

    ArtifactContent download(String artifactId);

    record ArtifactView(String id, String dialogId, String path, String mime, long size,
                        Instant createdAt) {}

    record ArtifactContent(String filename, String mime, byte[] bytes) {}
}