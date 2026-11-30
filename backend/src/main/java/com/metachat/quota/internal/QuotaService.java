package com.metachat.quota.internal;

import com.metachat.quota.api.QuotaExceededException;
import com.metachat.quota.api.TokenBudgets;
import com.metachat.quota.api.TokensConsumed;
import com.metachat.shared.MetachatProperties;
import com.metachat.shared.UserId;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.NoSuchElementException;

@Service
@RequiredArgsConstructor
public class QuotaService implements TokenBudgets {

    private final QuotaRepository quotas;
    private final TokenUsageRepository usage;
    private final MetachatProperties props;
    private final PlatformTransactionManager txManager;

    @Override
    @Transactional
    public BudgetView check(UserId userId) {
        QuotaEntity quota = ensureQuota(userId);
        long dailyUsed = usage.sumTokensSince(userId.value(), startOfDay());
        long monthlyUsed = usage.sumTokensSince(userId.value(), startOfMonth());
        if (dailyUsed >= quota.getDailyTokens()) {
            throw new QuotaExceededException("Дневной лимит токенов исчерпан");
        }
        if (monthlyUsed >= quota.getMonthlyTokens()) {
            throw new QuotaExceededException("Месячный лимит токенов исчерпан");
        }
        long remaining = quota.getDailyTokens() - dailyUsed;
        int budget = (int) Math.min(props.quota().perRunBudget(), remaining);
        return new BudgetView(budget, remaining, quota.getMaxConcurrent());
    }

    @Override
    @Transactional
    public UsageSummary summary(UserId userId) {
        QuotaEntity quota = ensureQuota(userId);
        return new UsageSummary(
                usage.sumTokensSince(userId.value(), startOfDay()), quota.getDailyTokens(),
                usage.sumTokensSince(userId.value(), startOfMonth()), quota.getMonthlyTokens());
    }

    @Override
    @Transactional
    public void setQuota(UserId userId, long dailyTokens, long monthlyTokens, int maxConcurrent) {
        QuotaEntity quota = ensureQuota(userId);
        quota.setDailyTokens(dailyTokens);
        quota.setMonthlyTokens(monthlyTokens);
        quota.setMaxConcurrent(maxConcurrent);
    }

    @ApplicationModuleListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onTokensConsumed(TokensConsumed event) {
        TokenUsageEntity e = new TokenUsageEntity();
        e.setUserId(event.userId().value());
        e.setDialogId(event.dialogId().value());
        e.setInputTokens(event.input());
        e.setOutputTokens(event.output());
        e.setModel(event.model());
        usage.save(e);
    }

    private QuotaEntity ensureQuota(UserId userId) {
        return quotas.findById(userId.value()).orElseGet(() -> provisionQuota(userId));
    }

    /**
     * Первый check()/summary() нового пользователя: параллельные транзакции иначе обе вставляют PK user_id
     * и одна падает с constraint violation (500). Арбитр — PK в БД: вставляем в отдельной транзакции,
     * при конфликте перечитываем созданную запись (безопасно для нескольких инстансов).
     */
    private QuotaEntity provisionQuota(UserId userId) {
        TransactionTemplate tx = new TransactionTemplate(txManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return tx.execute(status -> {
                QuotaEntity q = new QuotaEntity();
                q.setUserId(userId.value());
                q.setDailyTokens(props.quota().defaultDailyTokens());
                q.setMonthlyTokens(props.quota().defaultMonthlyTokens());
                q.setMaxConcurrent(props.quota().defaultMaxConcurrent());
                return quotas.saveAndFlush(q);
            });
        } catch (DataIntegrityViolationException race) {
            return quotas.findById(userId.value())
                    .orElseThrow(() -> new NoSuchElementException("Квота не найдена: " + userId.value()));
        }
    }

    private static Instant startOfDay() {
        return LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static Instant startOfMonth() {
        return LocalDate.now(ZoneOffset.UTC).withDayOfMonth(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }
}