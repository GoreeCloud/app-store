# SPDX-License-Identifier: AGPL-3.0-or-later
"""Local operator-only trust lifecycle commands; never run against production."""
import argparse
import os
from pathlib import Path

from .custody import QuarantineStore
from .trust import Policy, MAX_METADATA, TrustFailure
from .trust_state import TrustState, KINDS, REASONS
from .storage import StorageUnavailable


def main():
    parser=argparse.ArgumentParser()
    sub=parser.add_subparsers(dest="command",required=True)
    for command in ("bootstrap","rotate"):
        p=sub.add_parser(command)
        p.add_argument("--root",type=Path,required=True)
    p=sub.add_parser("revoke")
    p.add_argument("--kind",choices=KINDS,required=True)
    p.add_argument("--digest",required=True)
    p.add_argument("--reason",choices=REASONS,required=True)
    args=parser.parse_args()
    dsn=os.environ.get("GC_STORE_DATABASE_DSN")
    path=os.environ.get("GC_STORE_TRUST_POLICY")
    if not dsn or not path:
        parser.error("database and pinned trust policy must be explicitly configured")
    try:
        policy=Policy.from_file(Path(path))
        state=TrustState(QuarantineStore(dsn))
        if args.command=="revoke":
            changed=state.revoke(policy,args.kind,args.digest,args.reason)
        else:
            with args.root.open("rb") as f:
                raw=f.read(MAX_METADATA+1)
            changed=getattr(state,args.command)(policy,raw)
    except (OSError,TrustFailure,StorageUnavailable):
        parser.exit(1,"Trust operation refused; no change committed.\n")
    print("Trust state updated" if changed else "Identical existing state verified")


if __name__=="__main__":
    main()
