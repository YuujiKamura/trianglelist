"""Play の track に、有償・無償とも <versionCode> が一般に届く状態 (completed) で載っているかを、Play に直接聞く。

  python scripts/play_track.py production 1396

処理が成功と出ても、片方だけ別の track に載っていることがある (2026-12-25、7.99.3 の無償版)。
service account の JSON は環境変数 ANDROID_PUBLISHER_CREDENTIALS から読む。要 google-auth, requests。
"""
import json
import os
import sys

APPS = {"無償": "com.jpaver.myapplication", "有償": "com.paver.myapplication"}
API = "https://androidpublisher.googleapis.com/androidpublisher/v3/applications"


def live(track, code):
    """track の応答 (tracks.get) で、code が completed で載っているか。"""
    return any(r.get("status") == "completed" and str(code) in r.get("versionCodes", []) for r in track.get("releases", []))


def main(track, code):
    from google.auth.transport.requests import AuthorizedSession
    from google.oauth2 import service_account

    web = AuthorizedSession(service_account.Credentials.from_service_account_info(
        json.loads(os.environ["ANDROID_PUBLISHER_CREDENTIALS"]),
        scopes=["https://www.googleapis.com/auth/androidpublisher"]))
    ok = True
    for name, app in APPS.items():
        edit = web.post(f"{API}/{app}/edits", json={})
        edit.raise_for_status()
        url = f"{API}/{app}/edits/{edit.json()['id']}"
        got = web.get(f"{url}/tracks/{track}")
        web.delete(url)  # 読むだけ。確定しない
        got.raise_for_status()
        found = live(got.json(), code)
        ok &= found
        rows = [(r.get("status"), r.get("versionCodes")) for r in got.json().get("releases", [])]
        print(f"{name} {app} {track}: {rows} → {'OK' if found else f'{code} が載っていない'}")
    return ok


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(not main(sys.argv[1], sys.argv[2]))
