-- Один инстанс, три зоны (§6): app-схемы модулей (Flyway backend), langgraph (runtime), keycloak (отдельная БД).
CREATE DATABASE keycloak;
CREATE SCHEMA IF NOT EXISTS langgraph;