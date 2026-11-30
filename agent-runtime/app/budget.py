"""TokenBudgetMiddleware (P4): жёсткий потолок токенов на ход.

Единственный кастомный middleware runtime: mid-run stopping невозможен из Java,
поэтому бюджет проверяется после каждого вызова модели и ход завершается (jump_to=end).
"""

from __future__ import annotations

from typing import Any, NotRequired

from langchain.agents.middleware import AgentMiddleware, AgentState, hook_config
from langchain_core.messages import AIMessage


class BudgetState(AgentState):
    run_budget: NotRequired[int]
    run_used: NotRequired[int]


class TokenBudgetMiddleware(AgentMiddleware):
    state_schema = BudgetState

    def before_agent(self, state: BudgetState, runtime: Any) -> dict[str, Any] | None:
        ctx = getattr(runtime, "context", None)
        budget = int(getattr(ctx, "budget_tokens", 60000) or 60000)
        return {"run_budget": budget, "run_used": 0}

    @hook_config(can_jump_to=["end"])
    def after_model(self, state: BudgetState, runtime: Any) -> dict[str, Any] | None:
        messages = state.get("messages", [])
        last_ai = next((m for m in reversed(messages) if isinstance(m, AIMessage)), None)
        usage = getattr(last_ai, "usage_metadata", None) or {}
        used = int(state.get("run_used", 0)) + int(usage.get("total_tokens", 0))
        budget = int(state.get("run_budget", 60000))
        update: dict[str, Any] = {"run_used": used}
        if used >= budget:
            update["jump_to"] = "end"
        return update