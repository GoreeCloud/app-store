// SPDX-License-Identifier: AGPL-3.0-or-later
import {test} from "node:test";
import assert from "node:assert/strict";
import {parseInventory,inventoryPending} from "../src/inventory.ts";
const id="12345678-1234-1234-1234-123456789abc";
const report={submission_id:id,profile:"cyclonedx-1.6-flat-inventory-v1",manifest_sha256:"a".repeat(64),sbom_sha256:"b".repeat(64),artifact_sha256:"c".repeat(64),component_count:2,dependency_edges:2,components_missing_purl:1,components_missing_license:1,distinct_license_declarations:1,state:"inventory-inspected",distribution:"not-admitted",installation_enabled:false,unverified:[...inventoryPending]};
test("bounded actual inventory summary",()=>assert.deepEqual(parseInventory(report,id),report));
test("rejects impossible counts, admission and incomplete limitations",()=>{for(const patch of [{distribution:"admitted"},{installation_enabled:true},{unverified:[]},{component_count:2001},{components_missing_license:3},{dependency_edges:-1},{sbom_sha256:"bad"},{submission_id:"other"}])assert.throws(()=>parseInventory({...report,...patch},id))});
