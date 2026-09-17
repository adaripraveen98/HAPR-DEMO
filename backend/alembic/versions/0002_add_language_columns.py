"""Add language fields used by project and repair job models.

Revision ID: 0002_add_language_columns
Revises: 0001_initial
Create Date: 2026-09-08
"""

from __future__ import annotations

import sqlalchemy as sa
from alembic import op


revision = "0002_add_language_columns"
down_revision = "0001_initial"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.add_column("projects", sa.Column("language", sa.String(length=32), nullable=True))
    op.add_column(
        "repair_jobs",
        sa.Column("language", sa.String(length=32), nullable=True, server_default=sa.text("'auto'")),
    )


def downgrade() -> None:
    op.drop_column("repair_jobs", "language")
    op.drop_column("projects", "language")
