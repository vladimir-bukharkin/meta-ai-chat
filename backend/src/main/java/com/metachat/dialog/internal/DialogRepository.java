package com.metachat.dialog.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DialogRepository extends JpaRepository<DialogEntity, String> {

    List<DialogEntity> findByUserIdOrderByCreatedAtDesc(String userId);
}