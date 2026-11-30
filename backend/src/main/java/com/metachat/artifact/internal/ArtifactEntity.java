package com.metachat.artifact.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

@Entity
@Table(schema = "artifact", name = "artifacts")
@Getter
@Setter
@NoArgsConstructor
public class ArtifactEntity {

    @Id
    @Column(length = 36)
    private String id;

    @Column(name = "dialog_id", nullable = false, length = 64)
    private String dialogId;

    @Column(nullable = false)
    private String path;

    @Column(nullable = false, length = 128)
    private String mime;

    @Column(nullable = false)
    private long size;

    @Column(name = "storage_ref", nullable = false)
    private String storageRef;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}