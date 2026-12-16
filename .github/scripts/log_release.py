"""Derleme sonucunu taslak (herkese kapalı) 'derleme-gunlugu' sürümüne yazar."""
import json, os, subprocess, sys

job, outcome, path = sys.argv[1], sys.argv[2], sys.argv[3]
try:
    log = open(path, encoding="utf-8", errors="replace").read()
except OSError:
    log = "(günlük yok)"
lines = log.splitlines()
errs = [l for l in lines if l.startswith("e: ") or "error:" in l or "FAILURE" in l or "What went wrong" in l]
body = f"run {os.environ.get('GITHUB_RUN_NUMBER')} sha {os.environ.get('GITHUB_SHA','')[:7]} job={job} build={outcome}\n\n"
body += "HATALAR:\n" + "\n".join(errs[:60]) + "\n\nSON SATIRLAR:\n" + "\n".join(lines[-120:])
body = body[-120000:]
repo = os.environ["GITHUB_REPOSITORY"]

def api(*a, inp=None):
    return subprocess.run(["gh", "api", *a], input=inp, capture_output=True, text=True)

rels = json.loads(api(f"repos/{repo}/releases?per_page=100").stdout or "[]")
rid = next((r["id"] for r in rels if r.get("name") == "derleme-gunlugu"), None)
payload = json.dumps({"name": "derleme-gunlugu", "tag_name": "derleme-gunlugu", "draft": True, "body": body})
if rid:
    r = api("-X", "PATCH", f"repos/{repo}/releases/{rid}", "--input", "-", inp=payload)
else:
    r = api("-X", "POST", f"repos/{repo}/releases", "--input", "-", inp=payload)
print(r.returncode, r.stderr[:500])
