# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
import json
from pathlib import Path

import yaml
from jsonschema import Draft202012Validator
from referencing import Registry, Resource
from referencing.jsonschema import DRAFT202012

CONTRACTS = Path(__file__).resolve().parents[4] / "contracts"
CONTRACTS_URI = "https://github.com/Project-REN-AI/Ren-AI-football/blob/develop/contracts/"
INGESTION_API_URI = f"{CONTRACTS_URI}ingestion/openapi.yaml"
INGESTION_API = yaml.safe_load((CONTRACTS / "ingestion" / "openapi.yaml").read_text())
_REGISTRY = Registry().with_resources(
    [
        (INGESTION_API_URI, DRAFT202012.create_resource(INGESTION_API)),
        (
            f"{CONTRACTS_URI}problem/schema.json",
            Resource.from_contents(json.loads((CONTRACTS / "problem" / "schema.json").read_text())),
        ),
    ]
)


def ingestion_api_violations(schema: str, body: object) -> list[str]:
    """Return what makes ``body`` break the schema named ``schema`` in ``contracts/ingestion/openapi.yaml``."""
    validator = Draft202012Validator({"$ref": f"{INGESTION_API_URI}#/components/schemas/{schema}"}, registry=_REGISTRY)
    return [error.message for error in validator.iter_errors(body)]
