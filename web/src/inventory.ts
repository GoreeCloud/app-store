// SPDX-License-Identifier: AGPL-3.0-or-later
import {validId} from "./quarantine.ts";
export const inventoryPending=["inventory-completeness","license-rights","vulnerabilities","malware","release-admission"] as const;
export type InventoryReport={submission_id:string;profile:"cyclonedx-1.6-flat-inventory-v1";manifest_sha256:string;sbom_sha256:string;artifact_sha256:string;component_count:number;dependency_edges:number;components_missing_purl:number;components_missing_license:number;distinct_license_declarations:number;state:"inventory-inspected";distribution:"not-admitted";installation_enabled:false;unverified:string[]};
export function parseInventory(value:unknown,id:string):InventoryReport{
 if(value===null||typeof value!=="object"||Array.isArray(value))throw Error("Invalid inventory");
 const r=value as Record<string,unknown>;
 const keys=["submission_id","profile","manifest_sha256","sbom_sha256","artifact_sha256","component_count","dependency_edges","components_missing_purl","components_missing_license","distinct_license_declarations","state","distribution","installation_enabled","unverified"];
 if(!validId(id)||Object.keys(r).length!==keys.length||!keys.every(k=>Object.hasOwn(r,k))||r.submission_id!==id||r.profile!=="cyclonedx-1.6-flat-inventory-v1"||r.state!=="inventory-inspected"||r.distribution!=="not-admitted"||r.installation_enabled!==false)throw Error("Unsafe inventory");
 for(const k of ["manifest_sha256","sbom_sha256","artifact_sha256"])if(typeof r[k]!=="string"||! /^[0-9a-f]{64}$/.test(r[k] as string))throw Error("Invalid digest");
 const count=(k:string,max:number)=>typeof r[k]==="number"&&Number.isSafeInteger(r[k])&&Number(r[k])>=0&&Number(r[k])<=max;
 if(!count("component_count",2000)||!count("dependency_edges",20000)||!count("components_missing_purl",Number(r.component_count))||!count("components_missing_license",Number(r.component_count))||!count("distinct_license_declarations",32*Number(r.component_count)))throw Error("Invalid counts");
 const pending=r.unverified;
 if(!Array.isArray(pending)||pending.length!==inventoryPending.length||inventoryPending.some((k,i)=>pending[i]!==k))throw Error("Incomplete limitations");
 return r as InventoryReport;
}
