// SPDX-License-Identifier: AGPL-3.0-or-later
import {validId} from "./quarantine.ts";
export const assessmentKinds=["ci-attestation","sbom-content","malware-scan","license-rights","platform-signature"] as const;
export const assessmentStates=["missing","signed-development-pass","signed-development-fail","unverified","revoked"] as const;
type Kind=typeof assessmentKinds[number];
type State=typeof assessmentStates[number];
export type AssessmentReport={submission_id:string;assessments:{kind:Kind;state:State}[];distribution:"not-admitted";installation_enabled:false};
export function parseAssessments(value:unknown,id:string):AssessmentReport{
 if(value===null||typeof value!=="object"||Array.isArray(value))throw Error("Invalid assessment response");
 const r=value as Record<string,unknown>;
 const keys=["submission_id","assessments","distribution","installation_enabled"];
 if(!validId(id)||Object.keys(r).length!==keys.length||!keys.every(k=>Object.hasOwn(r,k))||r.submission_id!==id||r.distribution!=="not-admitted"||r.installation_enabled!==false||!Array.isArray(r.assessments)||r.assessments.length!==assessmentKinds.length)throw Error("Unsafe assessment report");
 for(const [i,item] of r.assessments.entries()){
  if(item===null||typeof item!=="object"||Array.isArray(item)||Object.keys(item).length!==2||item.kind!==assessmentKinds[i]||!assessmentStates.includes(item.state))throw Error("Invalid assessment entry");
 }
 return r as AssessmentReport;
}
