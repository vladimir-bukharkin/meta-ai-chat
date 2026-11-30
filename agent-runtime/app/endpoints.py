"""EndpointAdapter (P6): конфигурируемые профили Сбер / cloud.ru (§10)."""

from __future__ import annotations

import os

from langchain_core.language_models import BaseChatModel
from langchain_gigachat import GigaChat

from app.config import Settings


class EndpointConfigError(RuntimeError):
    pass


def build_chat_model(settings: Settings, model_name: str) -> BaseChatModel:
    if settings.mock_model:
        from app.mock_model import MockGigaChat

        return MockGigaChat()

    profile = settings.gigachat.active_profile()
    credentials = os.getenv(profile.credentials_env)
    if not credentials:
        raise EndpointConfigError(
            f"Не задан ключ GigaChat: env {profile.credentials_env} пуст. "
            "Заполните agent-runtime/.env (см. .env.example)."
        )
    if not profile.base_url:
        raise EndpointConfigError(
            f"Профиль {settings.gigachat.active}: base_url не настроен (фаза 0, §10)."
        )

    kwargs: dict = {
        "model": profile.model_map.get(model_name, model_name),
        "credentials": credentials,
        "scope": profile.scope,
        "timeout": settings.model_timeout_seconds,
        "profanity_check": False,
        "verify_ssl_certs": True,
        "streaming": True,
    }
    if profile.base_url:
        kwargs["base_url"] = profile.base_url
    if profile.auth_url:
        kwargs["auth_url"] = profile.auth_url
    ca_bundle = profile.ca_bundle or settings.gigachat_ca_bundle_file
    if ca_bundle:
        kwargs["ca_bundle_file"] = ca_bundle
    return GigaChat(**kwargs)


def list_models(settings: Settings) -> dict:
    """Диагностика 401: список моделей, доступных по ключу (GET /internal/models)."""
    if settings.mock_model:
        return {"models": [{"id": "MockGigaChat", "owned_by": "metachat"}]}

    from gigachat import GigaChat as SdkGigaChat

    profile = settings.gigachat.active_profile()
    credentials = os.getenv(profile.credentials_env)
    if not credentials:
        raise EndpointConfigError(f"Не задан ключ GigaChat: env {profile.credentials_env} пуст.")
    kwargs: dict = {"credentials": credentials, "scope": profile.scope}
    if profile.base_url:
        kwargs["base_url"] = profile.base_url
    if profile.auth_url:
        kwargs["auth_url"] = profile.auth_url
    ca_bundle = profile.ca_bundle or settings.gigachat_ca_bundle_file
    if ca_bundle:
        kwargs["ca_bundle_file"] = ca_bundle
    with SdkGigaChat(**kwargs) as client:
        models = client.get_models()
    return {"models": [m.model_dump(by_alias=True) for m in models.data]}