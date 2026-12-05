// SPDX-License-Identifier: AGPL-3.0-or-later
export const kinds=["artifact","sbom","provenance"] as const;
type Kind=typeof kinds[number];
export type Receipt={kind:Kind;sha256:string;size:number};
export type Inspection={submission_id:string;receipts:Receipt[];review:{decision:"reviewed"|"rejected";reason:string}|null;status:"awaiting-evidence"|"digest-matched"|"digest-reviewed"|"rejected";distribution:"not-admitted";installation_enabled:false};
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const digest=/^[0-9a-f]{64}$/;
export function validId(value:string){return uuid.test(value)}
function record(x:unknown):Record<string,unknown>{
 if(typeof x!=="object"||x===null||Array.isArray(x))throw Error("Invalid record");
 return x as Record<string,unknown>;
}
function exact(x:Record<string,unknown>,keys:string[]){return Object.keys(x).length===keys.length&&keys.every(k=>Object.hasOwn(x,k))}
function isKind(k:unknown):k is Kind{return typeof k==="string"&&kinds.includes(k as Kind)}
export function parseInspection(value:unknown,id:string):Inspection{
 const r=record(value);
 if(!validId(id)||!exact(r,["submission_id","receipts","review","status","distribution","installation_enabled"])||r.submission_id!==id||r.distribution!=="not-admitted"||r.installation_enabled!==false||!Array.isArray(r.receipts)||r.receipts.length>3)throw Error("Invalid custody response");
 const receipts=r.receipts.map(value=>{
   const b=record(value);
   if(!exact(b,["kind","sha256","size"])||!isKind(b.kind)||typeof b.sha256!=="string"||!digest.test(b.sha256)||typeof b.size!=="number"||!Number.isSafeInteger(b.size)||b.size<1||b.size>(b.kind==="artifact"?8388608:1048576))throw Error("Invalid receipt");
   return {kind:b.kind,sha256:b.sha256,size:b.size};
 });
 if(new Set(receipts.map(b=>b.kind)).size!==receipts.length)throw Error("Duplicate receipt");
 let review:Inspection["review"]=null;
 if(r.review!==null){
   const v=record(r.review);
   if(!exact(v,["decision","reason"])||typeof v.reason!=="string"||!(v.decision==="reviewed"&&v.reason==="digest-evidence-reviewed"&&receipts.length===3||v.decision==="rejected"&&["security-hold","invalid-evidence","rights-unresolved"].includes(v.reason)))throw Error("Invalid review");
   review={decision:v.decision as "reviewed"|"rejected",reason:v.reason};
 }
 const status=review?review.decision==="reviewed"?"digest-reviewed":"rejected":receipts.length===3?"digest-matched":"awaiting-evidence";
 if(r.status!==status)throw Error("Inconsistent status");
 return {submission_id:id,receipts,review,status,distribution:"not-admitted",installation_enabled:false};
}
