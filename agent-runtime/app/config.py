"""Конфигурация runtime. Секреты — из env/.env, не в коде и не в логах."""

from __future__ import annotations

from typing import Literal

from pydantic import AliasChoices, BaseModel, Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class EndpointProfile(BaseModel):
    """Профиль подключения GigaChat (§10): Сбер или cloud.ru."""

    base_url: str = "https://gigachat.devices.sberbank.ru/api/v1"
    auth_url: str = "https://ngw.devices.sberbank.ru:9443/api/v2/oauth"
    credentials_env: str = "GIGACHAT_CREDENTIALS"
    scope: str = "GIGACHAT_API_PERS"
    ca_bundle: str | None = None
    model_map: dict[str, str] = Field(default_factory=dict)


class GigaChatSettings(BaseModel):
    active: Literal["sber", "cloudru"] = "sber"
    sber: EndpointProfile = Field(default_factory=EndpointProfile)
    cloudru: EndpointProfile = Field(
        default_factory=lambda: EndpointProfile(base_url="", auth_url="")
    )

    def active_profile(self) -> EndpointProfile:
        return self.sber if self.active == "sber" else self.cloudru


class Settings(BaseSettings):
    model_config = SettingsConfigDict(
        env_file=".env", env_file_encoding="utf-8", env_nested_delimiter="__", extra="ignore"
    )

    service_token: str = "dev-service-token"
    storage_backend: Literal["sqlite", "postgres"] = "sqlite"
    postgres_dsn: str = "postgresql://metachat:metachat@localhost:5432/metachat"
    data_dir: str = "data"
    java_base_url: str = "http://localhost:8080"

    gigachat: GigaChatSettings = Field(default_factory=GigaChatSettings)
    # GIGACHAT_MODEL задокументирован в .env.example/ARCHITECTURE §10: биндим его (и DEFAULT_MODEL как fallback).
    default_model: str = Field(
        default="GigaChat-2-Max",
        validation_alias=AliasChoices("GIGACHAT_MODEL", "DEFAULT_MODEL"),
    )
    gigachat_ca_bundle_file: str | None = None
    mock_model: bool = False

    heartbeat_seconds: float = 15.0
    tool_manifest_refresh_seconds: float = 60.0
    model_timeout_seconds: float = 600.0

    @property
    def workspace_root(self) -> str:
        return f"{self.data_dir}/workspaces"

    @property
    def sqlite_path(self) -> str:
        return f"{self.data_dir}/runtime.sqlite3"


def get_settings() -> Settings:
    # GIGACHAT_CREDENTIALS читается SDK из os.environ — экспортируем .env явно
    from dotenv import load_dotenv

    load_dotenv()
    return Settings()