# SPDX-License-Identifier: AGPL-3.0-or-later
"""Development-only metadata staging. No artifact ingestion or promotion."""
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request, Response
from starlette.concurrency import run_in_threadpool

from .manifest import MAX_MANIFEST_BYTES, PackageManifest
from .publisher_auth import PublisherAuth, Principal
from .storage import Store, StorageUnavailable, SubmissionConflict, UnknownProduct


def publisher_router(store: Store, auth: PublisherAuth) -> APIRouter:
    router = APIRouter(prefix="/api/v1/publisher", tags=["publisher-preview"])

    def principal(request: Request, scope: str) -> Principal:
        p = auth.authenticate(request.headers.getlist("authorization"))
        if p is None:
            raise HTTPException(401, "authentication required",
                                headers={"WWW-Authenticate": "Bearer"})
        if scope not in p.scopes:
            raise HTTPException(403, "scope denied")
        return p

    @router.post("/submissions", status_code=201)
    async def stage(request: Request, response: Response) -> dict:
        p = principal(request, "submission:stage")
        if request.headers.get("content-type", "").split(";")[0].strip().lower() != "application/json":
            raise HTTPException(415, "JSON manifest required")
        content = bytearray()
        async for chunk in request.stream():
            if len(content) + len(chunk) > MAX_MANIFEST_BYTES:
                raise HTTPException(413, "manifest too large")
            content.extend(chunk)
        try:
            manifest = PackageManifest.from_bytes(bytes(content))
        except (ValueError, RecursionError):
            raise HTTPException(422, "invalid manifest") from None
        if not p.permits(manifest.product_id, "submission:stage"):
            raise HTTPException(403, "product scope denied")
        try:
            record, created = await run_in_threadpool(store.stage, manifest, p.subject)
        except UnknownProduct:
            raise HTTPException(422, "unknown product or platform") from None
        except SubmissionConflict:
            raise HTTPException(409, "version target conflict") from None
        except StorageUnavailable:
            raise HTTPException(503, "storage unavailable") from None
        response.status_code = 201 if created else 200
        return record.public_record()

    @router.get("/submissions/{submission_id}")
    def detail(request: Request, submission_id: UUID) -> dict:
        p = principal(request, "submission:read")
        try:
            record = store.get_submission(submission_id)
        except StorageUnavailable:
            raise HTTPException(503, "storage unavailable") from None
        if record is None or not p.permits(record.manifest.product_id, "submission:read"):
            raise HTTPException(404, "submission not found")
        return record.public_record()

    return router
