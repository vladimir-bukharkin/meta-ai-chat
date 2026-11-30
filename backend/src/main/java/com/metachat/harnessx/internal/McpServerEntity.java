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

@Entity
@Table(schema = "harnessx", name = "mcp_servers")
@Getter
@Setter
@NoArgsConstructor
public class McpServerEntity {

    @Id
    @Column(length = 36)
    private String id;

    @Column(nullable = false, unique = true, length = 64)
    private String name;

    @Column(nullable = false, length = 16)
    private String transport;

    @Column(nullable = false, length = 512)
    private String url;

    /** JSON: креды-ссылки (секреты в env Java), read_only_allowlist и пр. */
    @JdbcTypeCode(SqlTypes.LONGVARCHAR)
    @Column
    private String config;

    @Column(nullable = false)
    private boolean enabled = true;
}