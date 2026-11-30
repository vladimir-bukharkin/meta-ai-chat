package com.metachat.quota.api;

import com.metachat.shared.UserId;

/** Публичный API модуля quota (F6): лимиты и прозрачность потребления. */
public interface TokenBudgets {

    /** Отсечение до дорогого вызова; бросает QuotaExceededException при исчерпании. */
    BudgetView check(UserId userId);

    UsageSummary summary(UserId userId);

    void setQuota(UserId userId, long dailyTokens, long monthlyTokens, int maxConcurrent);

    record BudgetView(int budgetForRun, long remainingDaily, int maxConcurrent) {}

    record UsageSummary(long dailyUsed, long dailyLimit, long monthlyUsed, long monthlyLimit) {}
}