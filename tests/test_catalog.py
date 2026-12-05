# SPDX-License-Identifier: AGPL-3.0-or-later
import json
from pathlib import Path

import pytest
from fastapi.testclient import TestClient
from pydantic import ValidationError

from gc_store.api import CATALOG_PATH, create_app
from gc_store.catalog import Catalog, MAX_CATALOG_BYTES


@pytest.fixture
def client():
    with TestClient(create_app()) as c:
        yield c


def test_readiness_and_health(client):
    assert client.get("/healthz").json() == {"status": "ok"}
    assert client.get("/readyz").json() == {"status": "ready", "distribution": "disabled"}


def test_catalog_is_only_first_party_source_listing(client):
    response = client.get("/api/v1/products")
    assert response.status_code == 200
    body = response.json()
    assert body["total"] == 4
    assert [p["id"] for p in body["items"]] == ["app-store", "boards", "launcher", "notebook"]
    for item in body["items"]:
        assert item["publisher"] == "GoreeCloud"
        assert item["source_url"] == "https://github.com/GoreeCloud/" + item["id"]
        assert item["distribution"] == "not-admitted"
        assert item["installation_enabled"] is False
        assert "download_url" not in item
    assert response.headers["Cache-Control"] == "no-store"
    assert response.headers["X-Content-Type-Options"] == "nosniff"


@pytest.mark.parametrize(("params", "ids"), [
    ({"q": "  PRIVACY launcher "}, ["launcher"]),
    ({"q": "mood boards"}, ["boards"]),
    ({"q": "does not exist"}, []),
    ({"category": "productivity"}, ["boards", "notebook"]),
    ({"platform": "linux"}, ["app-store", "boards", "notebook"]),
    ({"category": "personalization", "platform": "linux"}, []),
    ({"limit": 1, "offset": 1}, ["boards"]),
    ({"offset": 4}, []),
])
def test_search_filter_pagination(client, params, ids):
    response = client.get("/api/v1/products", params=params)
    assert response.status_code == 200
    assert [p["id"] for p in response.json()["items"]] == ids


@pytest.mark.parametrize("params", [
    {"limit": 0}, {"limit": 101}, {"offset": -1}, {"offset": 1001},
    {"q": "x" * 121}, {"category": "third-party"}, {"platform": "invalid"},
])
def test_invalid_queries(client, params):
    assert client.get("/api/v1/products", params=params).status_code == 422


def test_product_details_and_no_mutation(client):
    assert client.get("/api/v1/products/launcher").json()["installation_enabled"] is False
    assert client.get("/api/v1/products/unknown").status_code == 404
    assert client.get("/api/v1/products/UPPER").status_code == 422
    assert client.post("/api/v1/products", json={}).status_code == 405
    assert client.get("/api/v1/downloads/launcher").status_code == 404
    assert client.post("/api/v1/publisher/promote", json={}).status_code == 404


@pytest.mark.parametrize("change", [
    lambda x: x["products"].append(x["products"][0]),
    lambda x: x["products"][0].update(id="../evil"),
    lambda x: x["products"][0].update(publisher="Other"),
    lambda x: x["products"][0].update(download_url="https://example.test/file"),
    lambda x: x["products"][0].update(source_url="https://example.test/repo"),
    lambda x: x["products"][0].update(installation_enabled=True),
    lambda x: x["products"][0].update(platforms=["android", "android"]),
    lambda x: x["products"][0].update(platforms=[]),
    lambda x: x["products"][0].update(maturity="stable"),
    lambda x: x.update(schema_version=2),
    lambda x: x.update(private_products=[]),
])
def test_invalid_catalog_rejected(tmp_path, change):
    data = json.loads(CATALOG_PATH.read_text())
    change(data)
    path = tmp_path / "bad.json"
    path.write_text(json.dumps(data))
    with pytest.raises(ValidationError):
        Catalog.from_path(path)
    with pytest.raises(ValidationError):
        with TestClient(create_app(path)):
            pass


@pytest.mark.parametrize("data", [
    b'{"schema_version":1,"schema_version":1,"products":[]}',
    b'{"schema_version":NaN,"products":[]}',
    b'{',
    b' ' * (MAX_CATALOG_BYTES + 1),
])
def test_invalid_encoding_duplicate_keys_and_bounds(tmp_path, data):
    path = tmp_path / "bad.json"
    path.write_bytes(data)
    with pytest.raises(ValueError):
        Catalog.from_path(path)


def test_missing_catalog_stops_startup(tmp_path):
    with pytest.raises(FileNotFoundError):
        with TestClient(create_app(tmp_path / "missing.json")):
            pass
