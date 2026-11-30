package com.metachat.identity.internal;

import com.metachat.identity.api.Users;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
public class UsersService implements Users {

    private final UserRepository repository;
    private final PlatformTransactionManager txManager;

    @Override
    @Transactional
    public UserView resolve(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new NoSuchElementException("Нет аутентификации");
        }
        String subject = authentication.getName();
        String resolvedUsername = subject;
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            String preferred = jwt.getClaimAsString("preferred_username");
            if (preferred != null) {
                resolvedUsername = preferred;
            }
        }
        final String username = resolvedUsername;
        String role = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(a -> a.startsWith("ROLE_"))
                .map(a -> a.substring(5))
                .filter(r -> r.equals("admin") || r.equals("architect"))
                .findFirst()
                .orElse("architect");
        UserEntity entity = repository.findById(subject).orElseGet(() -> provision(subject, username, role));
        return new UserView(entity.getId(), entity.getUsername(), entity.getRole());
    }

    /**
     * Provisioning при первом входе: два параллельных запроса нового subject'а иначе оба делают INSERT
     * и один падает с duplicate-key (500). Арбитр — PK в БД (безопасно для нескольких инстансов):
     * вставляем в отдельной транзакции, при конфликте перечитываем уже созданную запись.
     */
    private UserEntity provision(String subject, String username, String role) {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return tx.execute(status -> {
                UserEntity e = new UserEntity();
                e.setId(subject);
                e.setUsername(username);
                e.setRole(role);
                return repository.saveAndFlush(e);
            });
        } catch (DataIntegrityViolationException race) {
            return repository.findById(subject)
                    .orElseThrow(() -> new NoSuchElementException("Пользователь не найден: " + subject));
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UserView byId(String userId) {
        UserEntity e = repository.findById(userId)
                .orElseThrow(() -> new NoSuchElementException("Пользователь не найден: " + userId));
        return new UserView(e.getId(), e.getUsername(), e.getRole());
    }
}