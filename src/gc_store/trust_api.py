# SPDX-License-Identifier: AGPL-3.0-or-later
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request
from starlette.concurrency import run_in_threadpool

from .publisher_auth import PublisherAuth
from .storage import StorageUnavailable
from .quarantine import QuarantineNotFound, QuarantineConflict, IntegrityMismatch, ReviewDenied
from .trust import Bundle, Policy, TrustFailure, MAX_BUNDLE


def trust_router(store, auth: PublisherAuth, policy: Policy):
    router=APIRouter(prefix="/api/v1/publisher/submissions",tags=["trust-preview"])

    async def authorize(key: UUID, request: Request, scope="submission:read"):
        actor=auth.authenticate(request.headers.getlist("authorization"))
        if actor is None:
            raise HTTPException(401,"authentication required",headers={"WWW-Authenticate":"Bearer"})
        if scope not in actor.scopes:
            raise HTTPException(403,"scope denied")
        try:
            record=await run_in_threadpool(store.get_submission,key)
        except StorageUnavailable:
            raise HTTPException(503,"storage unavailable") from None
        if record is None or not actor.permits(record.manifest.product_id,scope):
            raise HTTPException(404,"submission not found")
        return actor

    @router.get("/{key}/trust/release-policy")
    async def policy_status(key: UUID, request: Request):
        await authorize(key,request)
        try:
            return await run_in_threadpool(store.release_status,key,policy)
        except (TrustFailure, IntegrityMismatch):
            raise HTTPException(422,"trust state invalid") from None
        except QuarantineNotFound:
            raise HTTPException(404,"submission not found") from None
        except StorageUnavailable:
            raise HTTPException(503,"storage unavailable") from None

    @router.post("/{key}/trust/verify")
    async def verify(key: UUID, request: Request):
        actor=await authorize(key,request,"trust:verify")
        if request.headers.get("content-type","").split(";")[0].strip().lower()!="application/json":
            raise HTTPException(415,"JSON bundle required")
        if request.headers.get("content-encoding","identity").lower()!="identity":
            raise HTTPException(415,"content encoding not supported")
        data=bytearray()
        async for chunk in request.stream():
            if len(data)+len(chunk)>MAX_BUNDLE:
                raise HTTPException(413,"bundle too large")
            data.extend(chunk)
        try:
            bundle=Bundle.parse(bytes(data))
            return await run_in_threadpool(store.verify_trust,key,bundle,policy,actor.subject)
        except (TrustFailure, IntegrityMismatch):
            raise HTTPException(422,"trust verification failed") from None
        except QuarantineNotFound:
            raise HTTPException(404,"submission not found") from None
        except ReviewDenied:
            raise HTTPException(403,"independent verifier required") from None
        except QuarantineConflict:
            raise HTTPException(409,"independent digest review required") from None
        except StorageUnavailable:
            raise HTTPException(503,"storage unavailable") from None
    return router
