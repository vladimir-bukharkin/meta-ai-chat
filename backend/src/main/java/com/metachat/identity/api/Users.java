package com.metachat.identity.api;

import org.springframework.security.core.Authentication;

/** Публичный API модуля identity. */
public interface Users {

    UserView resolve(Authentication authentication);

    UserView byId(String userId);

    record UserView(String id, String username, String role) {
        public boolean isAdmin() {
            return "admin".equals(role);
        }
    }
}