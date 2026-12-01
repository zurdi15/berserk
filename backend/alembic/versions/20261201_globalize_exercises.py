"""globalize exercise library rows

Revision ID: 20261201_globalize_exercises
Revises: f7a8b9c0d1e2
Create Date: 2026-12-01 23:35:00
"""

from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = "20261201_globalize_exercises"
down_revision: Union[str, Sequence[str], None] = ("f7a8b9c0d1e2", "870485170758")
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    # La biblioteca dejó de tener ejercicios privados: conservar la fila,
    # pero eliminar la propiedad que impedía a otros usuarios editarla.
    op.execute(sa.text("UPDATE exercises SET owner_id = NULL"))


def downgrade() -> None:
    # No se puede reconstruir de forma fiable el propietario anterior.
    pass
