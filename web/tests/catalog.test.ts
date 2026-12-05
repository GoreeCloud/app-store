// SPDX-License-Identifier: AGPL-3.0-or-later
import { test } from "node:test";
import assert from "node:assert/strict";
import { parsePage, parseProduct, sourceLink, catalogPath } from "../src/catalog.ts";
const product = {id:"launcher",title:"Launcher",summary:"Privacy-first launcher",category:"personalization",platforms:["android"],maturity:"historical-release-record",license:"Apache-2.0",publisher:"GoreeCloud",distribution:"not-admitted",installation_enabled:false,source_url:"https://github.com/GoreeCloud/launcher"};
test("accepts a non-admitted first-party listing",()=>{assert.deepEqual(parseProduct(product),product)});
test("rejects external source, publisher, artifact, unsupported state, duplicate platforms",()=>{
  for(const patch of [{source_url:"https://example.test"},{publisher:"Other"},{id:"../other"},{installation_enabled:true},{download_url:"https://example.test"},{distribution:"admitted"},{platforms:["android","android"]}]){
    assert.throws(()=>parseProduct({...product,...patch}));
  }
});
test("validates exact pagination and unique product IDs",()=>{
  assert.equal(parsePage({items:[product],total:1,limit:12,offset:0}).total,1);
  assert.throws(()=>parsePage({items:[product,product],total:2,limit:12,offset:0}));
  assert.throws(()=>parsePage({items:[product],total:2,limit:12,offset:0}));
  assert.throws(()=>parsePage({items:[],total:-1,limit:12,offset:0}));
});
test("encodes search terms and fixed source links",()=>{
  assert.equal(sourceLink("launcher"),"https://github.com/GoreeCloud/launcher");
  assert.throws(()=>sourceLink("evil/../other"));
  const p=new URL(catalogPath({q:"a & b",category:"productivity",platform:"web",offset:12}),"http://localhost");
  assert.equal(p.pathname,"/api/v1/products");assert.equal(p.searchParams.get("q"),"a & b");
  assert.equal(p.searchParams.get("offset"),"12");assert.equal(p.searchParams.get("category"),"productivity");
});
