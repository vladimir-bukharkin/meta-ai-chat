package com.metachat.shared;

/** Идентификатор пользователя = Keycloak subject. Ссылка на чужой модуль — только по ID. */
public record UserId(String value) {
    public UserId {
        if (value == null || value.isBlank() || value.length() > 64) {
            throw new IllegalArgumentException("Некорректный userId");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}