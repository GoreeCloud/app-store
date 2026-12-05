# SPDX-License-Identifier: AGPL-3.0-or-later
"""Public read-only API. This preview has no publishing or installation routes."""
from __future__ import annotations

from contextlib import asynccontextmanager
from pathlib import Path
from typing import Annotated, Literal

from fastapi import FastAPI, HTTPException, Path as ApiPath, Query, Request, Response
from pydantic import BaseModel

from .catalog import Catalog, Category, Platform, Maturity, License

CATALOG_PATH = Path(__file__).resolve().parents[2] / "catalog" / "products.json"


class Listing(BaseModel):
    id: str
    title: str
    summary: str
    category: Category
    platforms: list[Platform]
    maturity: Maturity
    license: License
    publisher: Literal["GoreeCloud"]
    source_url: str
    distribution: Literal["not-admitted"]
    installation_enabled: Literal[False]


class Page(BaseModel):
    items: list[Listing]
    total: int
    limit: int
    offset: int


def create_app(catalog_path: Path = CATALOG_PATH) -> FastAPI:
    @asynccontextmanager
    async def lifespan(app: FastAPI):
        # Invalid, unavailable or oversized catalog prevents readiness entirely.
        app.state.catalog = Catalog.from_path(catalog_path)
        yield

    app = FastAPI(
        title="GoreeCloud App Store — source catalog",
        version="0.1.0-dev",
        lifespan=lifespan,
    )

    @app.middleware("http")
    async def public_headers(request: Request, call_next):
        response = await call_next(request)
        response.headers["Cache-Control"] = "no-store"
        response.headers["X-Content-Type-Options"] = "nosniff"
        response.headers["Referrer-Policy"] = "no-referrer"
        return response

    @app.get("/healthz")
    def health() -> dict[str, str]:
        return {"status": "ok"}

    @app.get("/readyz")
    def ready(request: Request) -> dict[str, str]:
        if not isinstance(getattr(request.app.state, "catalog", None), Catalog):
            raise HTTPException(status_code=503, detail="catalog not ready")
        return {"status": "ready", "distribution": "disabled"}

    @app.get("/api/v1/products", response_model=Page)
    def products(
        request: Request,
        q: Annotated[str, Query(max_length=120)] = "",
        category: Category | None = None,
        platform: Platform | None = None,
        limit: Annotated[int, Query(ge=1, le=100)] = 24,
        offset: Annotated[int, Query(ge=0, le=1000)] = 0,
    ) -> dict:
        matches = request.app.state.catalog.search(q, category, platform)
        return {"items": [p.listing() for p in matches[offset:offset + limit]],
                "total": len(matches), "limit": limit, "offset": offset}

    @app.get("/api/v1/products/{product_id}", response_model=Listing)
    def detail(
        request: Request,
        product_id: Annotated[str, ApiPath(min_length=1, max_length=64, pattern=r"^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$")],
    ) -> dict:
        product = request.app.state.catalog.get(product_id)
        if product is None:
            raise HTTPException(status_code=404, detail="product not found")
        return product.listing()

    return app


app = create_app()
