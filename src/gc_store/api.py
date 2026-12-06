# SPDX-License-Identifier: AGPL-3.0-or-later
"""Public read-only API. This preview has no publishing or installation routes."""
from __future__ import annotations

from contextlib import asynccontextmanager
from pathlib import Path
import os
from typing import Annotated, Literal

from fastapi import FastAPI, HTTPException, Path as ApiPath, Query, Request, Response
from pydantic import BaseModel

from .catalog import Catalog, Category, Platform, Maturity, License
from .storage import PostgresStore, Store, StorageUnavailable
from .publisher_auth import PublisherAuth
from .publisher_api import publisher_router
from .custody import QuarantineStore
from .quarantine_api import quarantine_router
from .trust import Policy, TrustFailure
from .trust_state import TrustState
from .assessment import AssessmentPolicy
from .assessment_store import AssessmentStore
from .assessment_api import assessment_router
from .trust_api import trust_router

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


def create_app(catalog_path: Path = CATALOG_PATH, *, store: Store | None = None,
               publisher_auth: PublisherAuth | None = None,
               quarantine_enabled: bool = False, trust_policy: Policy | None = None,
               assessment_policy: AssessmentPolicy | None = None) -> FastAPI:
    if assessment_policy is not None and trust_policy is None:
        raise ValueError("assessment policy requires trust policy")
    if trust_policy is not None and not quarantine_enabled:
        raise ValueError("trust verification requires quarantine")
    if quarantine_enabled and (publisher_auth is None or not isinstance(store, QuarantineStore)):
        raise ValueError("quarantine requires explicit publisher and PostgreSQL configuration")
    if publisher_auth is not None and store is None:
        raise ValueError("publisher requires durable storage")

    assessments=AssessmentStore(store,trust_policy,assessment_policy) if assessment_policy is not None else None

    def current_catalog(request: Request) -> Catalog:
        if store is None:
            return request.app.state.catalog
        try:
            return store.catalog()
        except StorageUnavailable:
            raise HTTPException(503, "catalog storage unavailable") from None

    @asynccontextmanager
    async def lifespan(app: FastAPI):
        # Invalid, unavailable or oversized catalog prevents readiness entirely.
        app.state.catalog = store.catalog() if store is not None else Catalog.from_path(catalog_path)
        if quarantine_enabled:
            store.verify_schema()
        if trust_policy is not None:
            TrustState(store).ready(trust_policy)
        if assessments is not None:
            assessments.ready()
        yield

    app = FastAPI(
        title="GoreeCloud App Store — source catalog",
        version="0.7.0-dev",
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
        if not isinstance(current_catalog(request), Catalog):
            raise HTTPException(status_code=503, detail="catalog not ready")
        if quarantine_enabled:
            try:
                store.verify_schema()
                if trust_policy is not None:
                    TrustState(store).ready(trust_policy)
                if assessments is not None:
                    assessments.ready()
            except (StorageUnavailable, TrustFailure):
                raise HTTPException(503, "quarantine schema unavailable") from None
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
        matches = current_catalog(request).search(q, category, platform)
        return {"items": [p.listing() for p in matches[offset:offset + limit]],
                "total": len(matches), "limit": limit, "offset": offset}

    @app.get("/api/v1/products/{product_id}", response_model=Listing)
    def detail(
        request: Request,
        product_id: Annotated[str, ApiPath(min_length=1, max_length=64, pattern=r"^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$")],
    ) -> dict:
        product = current_catalog(request).get(product_id)
        if product is None:
            raise HTTPException(status_code=404, detail="product not found")
        return product.listing()

    if publisher_auth is not None and store is not None:
        app.include_router(publisher_router(store, publisher_auth))
        if quarantine_enabled:
            app.include_router(quarantine_router(store, publisher_auth))
            if trust_policy is not None:
                app.include_router(trust_router(store, publisher_auth, trust_policy))
                if assessments is not None:
                    app.include_router(assessment_router(store,publisher_auth,assessments))
    return app


def configured_app() -> FastAPI:
    dsn = os.environ.get("GC_STORE_DATABASE_DSN")
    config = os.environ.get("GC_STORE_PUBLISHER_CONFIG")
    # JSON-only default; never silently fall back to it when database is configured.
    flag = os.environ.get("GC_STORE_QUARANTINE", "0")
    if flag not in ("0", "1"):
        raise ValueError("invalid quarantine configuration")
    quarantine_enabled = flag == "1"
    store = (QuarantineStore(dsn) if quarantine_enabled else PostgresStore(dsn)) if dsn else None
    auth = PublisherAuth.from_file(Path(config)) if config else None
    policy_path = os.environ.get("GC_STORE_TRUST_POLICY")
    policy = Policy.from_file(Path(policy_path)) if policy_path else None
    assessment_path=os.environ.get("GC_STORE_ASSESSMENT_POLICY")
    assessment_policy=AssessmentPolicy.from_file(Path(assessment_path)) if assessment_path else None
    return create_app(store=store, publisher_auth=auth, quarantine_enabled=quarantine_enabled, trust_policy=policy,assessment_policy=assessment_policy)


app = configured_app()
