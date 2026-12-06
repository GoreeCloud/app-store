# SPDX-License-Identifier: AGPL-3.0-or-later
"""Opt-in publisher custody API; bytes are never served."""
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request, Response
from starlette.concurrency import run_in_threadpool

from .publisher_auth import PublisherAuth, Scope
from .quarantine import (
    BlobKind, ReviewRequest, blob_limit, IntegrityMismatch, ReviewDenied,
    QuarantineConflict, QuarantineNotFound,
)
from .storage import StorageUnavailable
from .trust import TrustFailure


def quarantine_router(store, auth: PublisherAuth):
    router = APIRouter(prefix="/api/v1/publisher/submissions", tags=["quarantine-preview"])

    def actor(request: Request, key: UUID, scope: Scope):
        p = auth.authenticate(request.headers.getlist("authorization"))
        if p is None:
            raise HTTPException(401, "authentication required", headers={"WWW-Authenticate":"Bearer"})
        if scope not in p.scopes:
            raise HTTPException(403, "scope denied")
        try:
            record = store.get_submission(key)
        except StorageUnavailable:
            raise HTTPException(503, "storage unavailable") from None
        if record is None or not p.permits(record.manifest.product_id, scope):
            raise HTTPException(404, "submission not found")
        return p

    def invoke(method, *args):
        try:
            return method(*args)
        except StorageUnavailable:
            raise HTTPException(503, "storage unavailable") from None
        except QuarantineNotFound:
            raise HTTPException(404, "submission not found") from None
        except QuarantineConflict:
            raise HTTPException(409, "quarantine state conflict") from None
        except TrustFailure:
            raise HTTPException(422,"unsupported or invalid inventory") from None
        except IntegrityMismatch:
            raise HTTPException(422, "byte integrity mismatch") from None
        except ReviewDenied:
            raise HTTPException(403, "independent review required") from None

    @router.get("/{key}/quarantine")
    def inspect(request: Request, key: UUID):
        actor(request, key, "submission:read")
        return invoke(store.inspect, key)

    @router.get("/{key}/inspection/sbom")
    def sbom_inspection(request: Request,key: UUID):
        actor(request,key,"submission:read")
        return invoke(store.inspect_sbom,key)

    @router.put("/{key}/quarantine/{kind}", status_code=201)
    async def ingest(request: Request, response: Response, key: UUID, kind: BlobKind):
        p = await run_in_threadpool(actor, request, key, "quarantine:upload")
        if request.headers.get("content-type", "").strip().lower() != "application/octet-stream":
            raise HTTPException(415, "raw octet stream required")
        if request.headers.get("content-encoding", "identity").lower() != "identity":
            raise HTTPException(415, "content encoding not supported")
        content = bytearray()
        async for chunk in request.stream():
            if len(content) + len(chunk) > blob_limit(kind):
                raise HTTPException(413, "blob too large")
            content.extend(chunk)
        record, created = await run_in_threadpool(invoke, store.ingest, key, kind, bytes(content), p.subject)
        response.status_code = 201 if created else 200
        return record

    @router.post("/{key}/review", status_code=201)
    async def review(request: Request, response: Response, key: UUID):
        p = await run_in_threadpool(actor, request, key, "quarantine:review")
        if request.headers.get("content-type", "").split(";")[0].strip().lower() != "application/json":
            raise HTTPException(415, "JSON required")
        content = bytearray()
        async for chunk in request.stream():
            if len(content) + len(chunk) > 1024:
                raise HTTPException(413, "review too large")
            content.extend(chunk)
        try:
            import json
            def unique(pairs):
                result = {}
                for k,v in pairs:
                    if k in result:
                        raise ValueError()
                    result[k]=v
                return result
            data = json.loads(content, object_pairs_hook=unique)
            value = ReviewRequest.model_validate(data, strict=True)
            if not value.valid():
                raise ValueError()
        except (ValueError, RecursionError):
            raise HTTPException(422, "invalid review") from None
        record, created = await run_in_threadpool(invoke, store.review, key, value, p.subject)
        response.status_code = 201 if created else 200
        return record

    return router
