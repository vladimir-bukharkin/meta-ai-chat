"""TokenBudgetMiddleware: потолок хода и jump_to=end."""

from types import SimpleNamespace

from langchain_core.messages import AIMessage, HumanMessage

from app.budget import TokenBudgetMiddleware


def _runtime(budget: int):
    return SimpleNamespace(context=SimpleNamespace(budget_tokens=budget))


def test_before_agent_resets_counters():
    mw = TokenBudgetMiddleware()
    update = mw.before_agent({"messages": []}, _runtime(1000))
    assert update == {"run_budget": 1000, "run_used": 0}


def test_after_model_accumulates_and_stops():
    mw = TokenBudgetMiddleware()
    msg = AIMessage(content="x", usage_metadata={"input_tokens": 60, "output_tokens": 50, "total_tokens": 110})
    state = {"messages": [HumanMessage(content="q"), msg], "run_budget": 100, "run_used": 0}
    update = mw.after_model(state, _runtime(100))
    assert update["run_used"] == 110
    assert update["jump_to"] == "end"


def test_after_model_continues_under_budget():
    mw = TokenBudgetMiddleware()
    msg = AIMessage(content="x", usage_metadata={"input_tokens": 10, "output_tokens": 10, "total_tokens": 20})
    state = {"messages": [msg], "run_budget": 1000, "run_used": 100}
    update = mw.after_model(state, _runtime(1000))
    assert update["run_used"] == 120
    assert "jump_to" not in update