// SPDX-License-Identifier: AGPL-3.0-or-later
import {validId} from "./quarantine.ts";
import {pending} from "./trust-report.ts";
export type PolicyReport={submission_id:string;evidence_state:"current"|"stale"|"unverified"|"revoked";status:"blocked";distribution:"not-admitted";installation_enabled:false;blockers:string[]};
export function parsePolicyReport(value:unknown,id:string):PolicyReport{
 if(value===null||typeof value!=="object"||Array.isArray(value))throw Error("Invalid policy report");
 const v=value as Record<string,unknown>;
 const keys=["submission_id","evidence_state","status","distribution","installation_enabled","blockers"];
 if(!validId(id)||Object.keys(v).length!==keys.length||!keys.every(k=>Object.hasOwn(v,k))||
 v.submission_id!==id||!["current","stale","unverified","revoked"].includes(String(v.evidence_state))||
 v.status!=="blocked"||v.distribution!=="not-admitted"||v.installation_enabled!==false)throw Error("Unsafe policy result");
 const expected=[...(v.evidence_state==="revoked"?["revoked"]:[]),...(v.evidence_state==="current"?[]:["current-development-evidence"]),...pending];
 const blockers=v.blockers;
 if(!Array.isArray(blockers)||blockers.length!==expected.length||expected.some((k,i)=>blockers[i]!==k))throw Error("Incomplete release policy");
 return v as PolicyReport;
}
