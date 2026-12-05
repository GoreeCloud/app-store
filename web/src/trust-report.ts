// SPDX-License-Identifier: AGPL-3.0-or-later
import {validId} from "./quarantine.ts";
export const pending=["platform-signature","sbom-content","ci-attestation","malware-scan","license-rights","production-identity","release-admission"] as const;
export const roles=["root","timestamp","snapshot","targets"] as const;
type Role=typeof roles[number];
export type TrustReport={submission_id:string;manifest_sha256:string;builder:string;metadata_versions:Record<Role,number>;expires:string;status:"development-evidence-verified";distribution:"not-admitted";installation_enabled:false;unverified:typeof pending[number][]};
function record(value:unknown):Record<string,unknown>{
 if(value===null||typeof value!=="object"||Array.isArray(value))throw Error("Invalid report");
 return value as Record<string,unknown>;
}
function exact(value:Record<string,unknown>,keys:readonly string[]){
 return Object.keys(value).length===keys.length&&keys.every(k=>Object.hasOwn(value,k));
}
export function parseTrustReport(value:unknown,id:string,now=Date.now()):TrustReport{
 const r=record(value);
 const unverified=r.unverified;
 if(!validId(id)||!exact(r,["submission_id","manifest_sha256","builder","metadata_versions","expires","status","distribution","installation_enabled","unverified"])||
 r.submission_id!==id||typeof r.manifest_sha256!=="string"||! /^[0-9a-f]{64}$/.test(r.manifest_sha256)||
 typeof r.builder!=="string"||r.builder.length>64||! /^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$/.test(r.builder)||
 r.status!=="development-evidence-verified"||r.distribution!=="not-admitted"||r.installation_enabled!==false||
 typeof r.expires!=="string"||r.expires.length>40||!Number.isFinite(Date.parse(r.expires))||Date.parse(r.expires)<=now||
 !Array.isArray(unverified)||unverified.length!==pending.length||pending.some((p,i)=>unverified[i]!==p))throw Error("Invalid trust result");
 const v=record(r.metadata_versions);
 if(!exact(v,roles)||roles.some(role=>typeof v[role]!=="number"||!Number.isSafeInteger(v[role])||Number(v[role])<1||Number(v[role])>2147483647))throw Error("Invalid metadata versions");
 return r as TrustReport;
}
