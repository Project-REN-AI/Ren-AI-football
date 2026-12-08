# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
from pathlib import Path

import yaml

ROOT_COMPOSE_FILE = Path(__file__).parents[4] / "compose.yaml"


def compose_image(service: str, compose_file: Path = ROOT_COMPOSE_FILE) -> str:
    """Return the ``image`` of ``service`` in ``compose_file``; raise LookupError if the service declares none."""
    services = yaml.safe_load(compose_file.read_text())["services"]
    image = (services.get(service) or {}).get("image")
    if not isinstance(image, str):
        raise LookupError(f"service {service} has no image in {compose_file}")
    return image
