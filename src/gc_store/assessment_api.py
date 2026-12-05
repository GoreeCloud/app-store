# SPDX-License-Identifier: AGPL-3.0-or-later
from uuid import UUID

from fastapi import APIRouter, HTTPException, Request, Response
from starlette.concurrency import run_in_threadpool

from .assessment import Assessment, MAX_ASSESSMENT
from .trust import TrustFailure
from .storage import StorageUnavailable
from .quarantine import QuarantineNotFound, QuarantineConflict, IntegrityMismatch, ReviewDenied


def assessment_router(store, auth, assessments):
    router=APIRouter(prefix="/api/v1/publisher/submissions",tags=["assessment-preview"])

    async def authorize(key,request,scope):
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

    async def invoke(fn,*args):
        try:
            return await run_in_threadpool(fn,*args)
        except (TrustFailure, IntegrityMismatch):
            raise HTTPException(422,"assessment verification failed") from None
        except QuarantineNotFound:
            raise HTTPException(404,"submission not found") from None
        except ReviewDenied:
            raise HTTPException(403,"independent assessment principal required") from None
        except QuarantineConflict:
            raise HTTPException(409,"independent digest review required") from None
        except StorageUnavailable:
            raise HTTPException(503,"storage unavailable") from None

    @router.get("/{key}/assessments")
    async def status(key:UUID,request:Request):
        await authorize(key,request,"submission:read")
        return await invoke(assessments.status,key)

    @router.post("/{key}/assessments",status_code=201)
    async def record(key:UUID,request:Request,response:Response):
        actor=await authorize(key,request,"assessment:record")
        if request.headers.get("content-type","").split(";")[0].strip().lower()!="application/json":
            raise HTTPException(415,"JSON required")
        if request.headers.get("content-encoding","identity").lower()!="identity":
            raise HTTPException(415,"content encoding not supported")
        data=bytearray()
        async for chunk in request.stream():
            if len(data)+len(chunk)>MAX_ASSESSMENT:
                raise HTTPException(413,"assessment too large")
            data.extend(chunk)
        try:
            value=Assessment.parse(bytes(data))
        except TrustFailure:
            raise HTTPException(422,"assessment verification failed") from None
        result,created=await invoke(assessments.record,key,value,actor.subject)
        response.status_code=201 if created else 200
        return result
    return router
