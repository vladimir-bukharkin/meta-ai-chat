package com.metachat.artifact.api;

import com.metachat.shared.DialogId;

/** Доменное событие: агент создал файл (потребитель — audit). */
public record ArtifactCreated(DialogId dialogId, String artifactId, String path, String mime, long size) {
}