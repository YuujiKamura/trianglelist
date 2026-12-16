#!/usr/bin/env python3
"""
Trianglelist オートレイアウト 30日間パス救済用パスコード発行ツール。

使い方:
  python scripts/issue_pass_code.py <端末ID> [付与日数=30] [コード有効日数=7]

例:
  python scripts/issue_pass_code.py A3F9-8B21
  python scripts/issue_pass_code.py A3F9-8B21 30 14
"""

import datetime
import hashlib
import hmac
import sys

SECRET = b"tl-autolayout-recovery-2026-v1"
JST = datetime.timezone(datetime.timedelta(hours=9))


def issue_code(device_id: str, days: int = 30, valid_for_days: int = 7) -> str:
    norm_id = device_id.strip().upper()
    expire_date = datetime.datetime.now(JST).date() + datetime.timedelta(days=valid_for_days)
    yymmdd = expire_date.strftime("%y%m%d")
    payload = f"{norm_id}:{days}:{yymmdd}".encode("utf-8")
    sig = hmac.new(SECRET, payload, hashlib.sha256).hexdigest()[:8].upper()
    return f"{days}-{yymmdd}-{sig}"


def main() -> int:
    if len(sys.argv) < 2:
        print("Usage: python scripts/issue_pass_code.py <DEVICE_ID> [DAYS=30] [VALID_FOR_DAYS=7]")
        return 1
    device_id = sys.argv[1]
    days = int(sys.argv[2]) if len(sys.argv) >= 3 else 30
    valid_for_days = int(sys.argv[3]) if len(sys.argv) >= 4 else 7
    code = issue_code(device_id, days, valid_for_days)
    print(code)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
