# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from dataclasses import dataclass


@dataclass(frozen=True)
class Edition:
    """One Competition/Season of the StatsBomb Open Data, by the ids StatsBomb gives them."""

    competition: int
    season: int
