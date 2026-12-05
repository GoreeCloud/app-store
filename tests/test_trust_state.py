# SPDX-License-Identifier: AGPL-3.0-or-later
from datetime import timedelta
import pytest
from securesystemslib.signer import CryptoSigner
from tuf.api.metadata import Metadata, Root, Role
from gc_store.trust import TrustFailure
from gc_store.trust_state import check_watermark, check_clock, validate_rotation, parse_root, release_policy
from test_trust import fixture


def test_watermarks_and_clock():
    _,_,_,_,now=fixture()
    check_watermark(None,1,"a")
    check_watermark((5,"a"),5,"a")
    check_watermark((5,"a"),6,"b")
    for version,digest in [(4,"a"),(5,"b")]:
        with pytest.raises(TrustFailure):
            check_watermark((5,"a"),version,digest)
    check_clock(now,now)
    with pytest.raises(TrustFailure):
        check_clock(now,now-timedelta(seconds=1))


@pytest.mark.parametrize("version,expired,old_sig,new_sig,valid",[
    (2,False,True,True,True),(3,False,True,True,False),
    (1,False,True,True,False),(2,True,True,True,False),
    (2,False,False,True,False),(2,False,True,False,False),
])
def test_rotation_thresholds_and_versions(version,expired,old_sig,new_sig,valid):
    _,_,bundle,policy,now,keys,_=fixture(return_keys=True)
    new_keys={role:CryptoSigner.generate_ed25519() for role in keys}
    candidate=Metadata(Root(version=version,expires=now+timedelta(days=-1 if expired else 1),
        keys={s.public_key.keyid:s.public_key for s in new_keys.values()},
        roles={name:Role([s.public_key.keyid],1) for name,s in new_keys.items()}))
    if new_sig:
        candidate.sign(new_keys["root"])
    if old_sig:
        candidate.sign(keys["root"],append=new_sig)
    if valid:
        assert validate_rotation(bundle.raw("root"),candidate.to_bytes(),policy,now).signed.version==2
    else:
        with pytest.raises(TrustFailure):
            validate_rotation(bundle.raw("root"),candidate.to_bytes(),policy,now)


def test_release_policy_never_admits():
    for report in (None,{"current":True},{"installation_enabled":True}):
        for revoked in (True,False):
            decision=release_policy(report,revoked=revoked)
            assert decision["status"]=="blocked"
            assert decision["distribution"]=="not-admitted"
            assert decision["installation_enabled"] is False
            assert "release-admission" in decision["blockers"]
            assert ("revoked" in decision["blockers"])==revoked
