# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pydantic import BaseModel, ConfigDict
from pydantic.alias_generators import to_camel


class CamelModel(BaseModel):
    """A response body whose JSON fields are the camelCase of the Python ones."""

    model_config = ConfigDict(alias_generator=to_camel, populate_by_name=True)
