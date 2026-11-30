package com.metachat.harnessx.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(schema = "harnessx", name = "skills")
@Getter
@Setter
@NoArgsConstructor
public class SkillEntity {

    @Id
    @Column(length = 64)
    private String name;

    @Column(length = 1024)
    private String description;

    @Column(name = "task_type", nullable = false, length = 64)
    private String taskType = "general";

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String content;

    @Column(nullable = false)
    private int version = 1;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt = Instant.now();
}