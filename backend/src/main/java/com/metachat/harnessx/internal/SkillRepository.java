package com.metachat.harnessx.internal;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SkillRepository extends JpaRepository<SkillEntity, String> {

    List<SkillEntity> findByEnabledTrue();
}