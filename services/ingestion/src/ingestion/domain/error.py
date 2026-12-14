# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from typing import NewType

ProblemCode = NewType("ProblemCode", str)
"""Stable identity of a Problem, ``<domain>.<kebab-case>``, registered in ``contracts/problem/codes.yaml``."""


class DomainError(Exception):
    """A business rule violation detected by the domain, identified by its ProblemCode.

    Carries no HTTP status nor any other transport detail; ``detail`` is an English explanation for developers.
    """

    def __init__(self, code: ProblemCode, detail: str) -> None:
        super().__init__(detail)
        self.code = code
        self.detail = detail
