package com.metachat.dialog.internal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;

@Entity
@Table(schema = "dialog", name = "messages")
@Getter
@Setter
@NoArgsConstructor
public class MessageEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "dialog_id", nullable = false, length = 64)
    private String dialogId;

    @Column(nullable = false, length = 16)
    private String role;

    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column(nullable = false)
    private String content;

    /** JSON-сериализованные метаданные (usage, tools); TEXT ради переносимости H2/Postgres. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column
    private String meta;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt = Instant.now();
}