"""Initial local HAPR schema

Revision ID: 0001_initial
Revises:
Create Date: 2026-07-19
"""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op
from sqlalchemy.dialects import postgresql


revision = "0001_initial"
down_revision = None
branch_labels = None
depends_on = None


uuid_pk = postgresql.UUID(as_uuid=True)
jsonb = postgresql.JSONB


def upgrade() -> None:
    op.create_table(
        "users",
        sa.Column("id", uuid_pk, primary_key=True, nullable=False),
        sa.Column("email", sa.String(length=320), nullable=False),
        sa.Column("password_hash", sa.String(length=255), nullable=False),
        sa.Column("role", sa.String(length=32), nullable=False),
        sa.Column("is_active", sa.Boolean(), nullable=False, server_default=sa.text("true")),
        sa.Column("last_login_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.PrimaryKeyConstraint("id"),
        sa.UniqueConstraint("email"),
    )
    op.create_index(op.f("ix_users_email"), "users", ["email"], unique=False)

    op.create_table(
        "projects",
        sa.Column("id", uuid_pk, primary_key=True, nullable=False),
        sa.Column("owner_user_id", uuid_pk, sa.ForeignKey("users.id"), nullable=False),
        sa.Column("name", sa.String(length=255), nullable=False),
        sa.Column("source_kind", sa.String(length=32), nullable=False),
        sa.Column("source_path", sa.String(length=1024), nullable=True),
        sa.Column("source_zip_path", sa.String(length=1024), nullable=True),
        sa.Column("repository_url", sa.String(length=1024), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "bugs",
        sa.Column("id", uuid_pk, primary_key=True, nullable=False),
        sa.Column("project_id", uuid_pk, sa.ForeignKey("projects.id"), nullable=False),
        sa.Column("commit_hash", sa.String(length=128), nullable=True),
        sa.Column("failing_tests", jsonb, nullable=False, server_default=sa.text("'{}'::jsonb")),
        sa.Column("description", sa.Text(), nullable=True),
        sa.Column("status", sa.String(length=32), nullable=False, server_default=sa.text("'open'")),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "repair_jobs",
        sa.Column("id", uuid_pk, primary_key=True, nullable=False),
        sa.Column("owner_user_id", uuid_pk, sa.ForeignKey("users.id"), nullable=False),
        sa.Column("project_id", uuid_pk, sa.ForeignKey("projects.id"), nullable=False),
        sa.Column("bug_id", uuid_pk, sa.ForeignKey("bugs.id"), nullable=False),
        sa.Column("status", sa.String(length=32), nullable=False, server_default=sa.text("'queued'")),
        sa.Column("current_generation", sa.Integer(), nullable=False, server_default=sa.text("0")),
        sa.Column("population_size", sa.Integer(), nullable=False, server_default=sa.text("40")),
        sa.Column("max_generations", sa.Integer(), nullable=False, server_default=sa.text("10")),
        sa.Column("llm_strategy", sa.String(length=64), nullable=False, server_default=sa.text("'adaptive'")),
        sa.Column("max_cost_usd", sa.Numeric(12, 4), nullable=False, server_default=sa.text("1.0")),
        sa.Column("best_fitness", sa.Numeric(6, 4), nullable=True),
        sa.Column("cost_usd", sa.Numeric(12, 4), nullable=False, server_default=sa.text("0.0")),
        sa.Column("total_tokens", sa.Integer(), nullable=False, server_default=sa.text("0")),
        sa.Column("tier", sa.String(length=32), nullable=True),
        sa.Column("operators_used", jsonb, nullable=False, server_default=sa.text("'{}'::jsonb")),
        sa.Column("failing_tests", jsonb, nullable=False, server_default=sa.text("'{}'::jsonb")),
        sa.Column("result_diff", sa.Text(), nullable=True),
        sa.Column("result_summary", sa.Text(), nullable=True),
        sa.Column("project_source_path", sa.String(length=1024), nullable=True),
        sa.Column("project_zip_path", sa.String(length=1024), nullable=True),
        sa.Column("error_message", sa.Text(), nullable=True),
        sa.Column("started_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("completed_at", sa.DateTime(timezone=True), nullable=True),
        sa.Column("config", jsonb, nullable=False, server_default=sa.text("'{}'::jsonb")),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "patches",
        sa.Column("id", uuid_pk, primary_key=True, nullable=False),
        sa.Column("job_id", uuid_pk, sa.ForeignKey("repair_jobs.id"), nullable=False),
        sa.Column("project_id", uuid_pk, sa.ForeignKey("projects.id"), nullable=False),
        sa.Column("bug_id", uuid_pk, sa.ForeignKey("bugs.id"), nullable=False),
        sa.Column("generation", sa.Integer(), nullable=False),
        sa.Column("rank", sa.Integer(), nullable=False, server_default=sa.text("1")),
        sa.Column("fitness", sa.Numeric(6, 4), nullable=False, server_default=sa.text("0.0")),
        sa.Column("diff", sa.Text(), nullable=False),
        sa.Column("plausible", sa.Boolean(), nullable=False, server_default=sa.text("false")),
        sa.Column("needs_review", sa.Boolean(), nullable=False, server_default=sa.text("true")),
        sa.Column("operators_used", jsonb, nullable=False, server_default=sa.text("'{}'::jsonb")),
        sa.Column("cost_usd", sa.Numeric(12, 4), nullable=False, server_default=sa.text("0.0")),
        sa.Column("tier", sa.String(length=32), nullable=False, server_default=sa.text("'local'")),
        sa.Column("summary", sa.Text(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "llm_calls",
        sa.Column("id", uuid_pk, primary_key=True, nullable=False),
        sa.Column("job_id", uuid_pk, sa.ForeignKey("repair_jobs.id"), nullable=False),
        sa.Column("patch_id", uuid_pk, sa.ForeignKey("patches.id"), nullable=True),
        sa.Column("tier", sa.String(length=32), nullable=False),
        sa.Column("provider", sa.String(length=64), nullable=False),
        sa.Column("model", sa.String(length=128), nullable=False),
        sa.Column("prompt_tokens", sa.Integer(), nullable=False, server_default=sa.text("0")),
        sa.Column("completion_tokens", sa.Integer(), nullable=False, server_default=sa.text("0")),
        sa.Column("total_tokens", sa.Integer(), nullable=False, server_default=sa.text("0")),
        sa.Column("latency_ms", sa.Integer(), nullable=False, server_default=sa.text("0")),
        sa.Column("cost_usd", sa.Numeric(12, 4), nullable=False, server_default=sa.text("0.0")),
        sa.Column("prompt_text", sa.Text(), nullable=False),
        sa.Column("response_text", sa.Text(), nullable=False),
        sa.Column("call_metadata", jsonb, nullable=False, server_default=sa.text("'{}'::jsonb")),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.PrimaryKeyConstraint("id"),
    )

    op.create_table(
        "repair_job_events",
        sa.Column("id", uuid_pk, primary_key=True, nullable=False),
        sa.Column("job_id", uuid_pk, sa.ForeignKey("repair_jobs.id"), nullable=False),
        sa.Column("sequence", sa.Integer(), nullable=False),
        sa.Column("event_type", sa.String(length=64), nullable=False),
        sa.Column("generation", sa.Integer(), nullable=True),
        sa.Column("payload", jsonb, nullable=False, server_default=sa.text("'{}'::jsonb")),
        sa.Column("created_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.Column("updated_at", sa.DateTime(timezone=True), nullable=False, server_default=sa.text("now()")),
        sa.PrimaryKeyConstraint("id"),
    )


def downgrade() -> None:
    op.drop_table("repair_job_events")
    op.drop_table("llm_calls")
    op.drop_table("patches")
    op.drop_table("repair_jobs")
    op.drop_table("bugs")
    op.drop_table("projects")
    op.drop_index(op.f("ix_users_email"), table_name="users")
    op.drop_table("users")