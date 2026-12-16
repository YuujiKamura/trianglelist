#!/usr/bin/env python3
"""Fetch Google Play Vitals (crash/ANR rates, error issues) and production track info
for com.jpaver.myapplication (free) and com.paver.myapplication (full)
using a Play Console service account JSON.
"""

import json
import os
import sys
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

from google.auth.transport.requests import Request
from google.oauth2 import service_account

PACKAGES = [
    ("free", "com.jpaver.myapplication"),
    ("full", "com.paver.myapplication"),
]

SCOPES = [
    "https://www.googleapis.com/auth/playdeveloperreporting",
    "https://www.googleapis.com/auth/androidpublisher",
]


def get_token(sa_path: str) -> str:
    creds = service_account.Credentials.from_service_account_file(sa_path, scopes=SCOPES)
    creds.refresh(Request())
    return creds.token


def api_call(url: str, token: str, payload: dict | None = None) -> tuple[int, dict]:
    data = json.dumps(payload).encode("utf-8") if payload is not None else None
    req = urllib.request.Request(
        url,
        data=data,
        method="POST" if payload is not None else "GET",
        headers={
            "Authorization": f"Bearer {token}",
            "Content-Type": "application/json",
        },
    )
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            body = resp.read().decode("utf-8")
            return resp.status, json.loads(body) if body else {}
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(body)
        except Exception:
            parsed = {"raw": body}
        return e.code, parsed


def daterange_days(days: int) -> tuple[dict, dict]:
    end = datetime.now(timezone.utc).date() - timedelta(days=1)
    start = end - timedelta(days=days - 1)
    return (
        {"year": start.year, "month": start.month, "day": start.day},
        {"year": end.year, "month": end.month, "day": end.day},
    )


def print_metric(title: str, status: int, body: dict):
    print(f"  [{title}] HTTP {status}")
    if status != 200:
        err = body.get("error", body)
        print(f"    error: {json.dumps(err, ensure_ascii=False)[:400]}")
        return
    rows = body.get("rows", [])
    print(f"    rows={len(rows)}")
    for r in rows[-7:]:
        st = r.get("startTime", {})
        d_str = f"{st.get('year')}-{st.get('month'):02d}-{st.get('day'):02d}" if st else "?"
        metrics = {m["metric"]: m.get("decimalValue", {}).get("value") for m in r.get("metrics", [])}
        print(f"    {d_str}: {metrics}")


def check_track(pkg: str, token: str):
    st, edit = api_call(
        f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{pkg}/edits",
        token,
        payload={},
    )
    if st != 200:
        print(f"  [tracks] HTTP {st}: {json.dumps(edit.get('error', edit), ensure_ascii=False)[:300]}")
        return
    edit_id = edit["id"]
    st2, tracks = api_call(
        f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{pkg}/edits/{edit_id}/tracks",
        token,
    )
    if st2 != 200:
        print(f"  [tracks] HTTP {st2}: {tracks}")
        return
    for t in tracks.get("tracks", []):
        rels = [
            f"{r.get('status')} vc={r.get('versionCodes')} name={r.get('name')}"
            for r in t.get("releases", [])
        ]
        print(f"  [track:{t.get('track')}] {', '.join(rels)}")


def main():
    sa_path = os.environ.get("GOOGLE_APPLICATION_CREDENTIALS") or (sys.argv[1] if len(sys.argv) > 1 else "")
    if not sa_path or not os.path.isfile(sa_path):
        print("Service account JSON not found.", file=sys.stderr)
        sys.exit(1)

    token = get_token(sa_path)
    start_d, end_d = daterange_days(14)

    for label, pkg in PACKAGES:
        print(f"\n=== {label} ({pkg}) ===")
        check_track(pkg, token)

        for metric_set, metric_names in [
            ("crashRateMetricSet", ["crashRate", "distinctUsers"]),
            ("anrRateMetricSet", ["anrRate", "distinctUsers"]),
        ]:
            url = f"https://playdeveloperreporting.googleapis.com/v1beta1/apps/{pkg}/{metric_set}:query"
            st, body = api_call(
                url,
                token,
                payload={
                    "timelineSpec": {
                        "aggregationPeriod": "DAILY",
                        "startTime": start_d,
                        "endTime": end_d,
                    },
                    "metrics": metric_names,
                },
            )
            print_metric(metric_set, st, body)

        st_err, body_err = api_call(
            f"https://playdeveloperreporting.googleapis.com/v1beta1/apps/{pkg}/errorIssues:search?pageSize=5",
            token,
        )
        print(f"  [errorIssues] HTTP {st_err}")
        if st_err == 200:
            issues = body_err.get("errorIssues", [])
            print(f"    count={len(issues)}")
            for iss in issues:
                print(
                    f"    - {iss.get('type')} users={iss.get('distinctUsers')} "
                    f"reports={iss.get('errorReportCount')} cause={str(iss.get('cause', ''))[:120]}"
                )
        else:
            print(f"    error: {json.dumps(body_err.get('error', body_err), ensure_ascii=False)[:300]}")


if __name__ == "__main__":
    main()
