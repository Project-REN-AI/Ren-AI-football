# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pydantic import BaseModel, ConfigDict
from pydantic.alias_generators import to_camel

INT64_MAX = 2**63 - 1
"""The largest integer a parameter takes: the 64-bit integers of the databases bound every id, offset and version."""


class CamelModel(BaseModel):
    """A response body whose JSON fields are the camelCase of the Python ones."""

    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)
