package com.metachat.artifact.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ArtifactRepository extends JpaRepository<ArtifactEntity, String> {

    List<ArtifactEntity> findByDialogIdOrderByCreatedAtDesc(String dialogId);

    Optional<ArtifactEntity> findByDialogIdAndPath(String dialogId, String path);
}