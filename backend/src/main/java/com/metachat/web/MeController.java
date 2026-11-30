package com.metachat.web;

import com.metachat.identity.api.Users;
import com.metachat.quota.api.TokenBudgets;
import com.metachat.shared.UserId;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class MeController {

    private final Users users;
    private final TokenBudgets quotas;

    @GetMapping("/me")
    public Users.UserView me(Authentication auth) {
        return users.resolve(auth);
    }

    @GetMapping("/usage/me")
    public TokenBudgets.UsageSummary usage(Authentication auth) {
        return quotas.summary(new UserId(users.resolve(auth).id()));
    }
}