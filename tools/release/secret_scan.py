"""Scan tracked files and reachable Git blobs without printing credential values.
Run: python tools/release/secret_scan.py [--history] [--artifact path.apk]
A match is a review candidate, not an assertion that a credential is valid.
"""
import argparse, hashlib, json, re, subprocess, zipfile
from pathlib import Path
parser = argparse.ArgumentParser()
parser.add_argument("--history", action="store_true")
parser.add_argument("--include-untracked", action="store_true")
parser.add_argument("--directory", action="append", default=[])
parser.add_argument("--artifact", action="append", default=[])
args = parser.parse_args()
patterns = {
    "OpenAI-style": re.compile(rb"(?<![A-Za-z0-9])sk-[A-Za-z0-9_-]{16,}"),
    "Hugging-Face-style": re.compile(rb"(?<![A-Za-z0-9])hf_[A-Za-z0-9]{20,}"),
    "Google-API-style": re.compile(rb"AIza[A-Za-z0-9_-]{30,}"),
    "Bearer-value": re.compile(rb"Bearer[ \t]+([A-Za-z0-9_.~-]{8,})"),
}
findings=[]
counts={"tracked_files":0,"history_blobs":0,"artifact_entries":0,"intermediate_files":0}
prefix_counts={}
def inspect(data, location, scope):
    for prefix in [b"sk-", b"Bearer", b"hf_", b"AIza"]:
        key=scope+":"+prefix.decode()
        prefix_counts[key]=prefix_counts.get(key,0)+data.count(prefix)
    for kind, pattern in patterns.items():
        for m in pattern.finditer(data):
            token=m.group(1) if kind=="Bearer-value" else m.group()
            lower=token.lower()
            classification="REVIEW REQUIRED"
            if any(x in lower for x in [b"example",b"placeholder",b"dummy",b"redacted",b"your-key",b"test-key"]): classification="placeholder"
            findings.append({"scope":scope,"location":location,"line_or_byte":data[:m.start()].count(b"\n")+1 if b"\0" not in data[:4096] else m.start(),"kind":kind,"classification":classification,"length":len(token),"fingerprint":hashlib.sha256(token).hexdigest()[:12]})
file_args=["git","ls-files","-z"]
if args.include_untracked: file_args += ["--cached","--others","--exclude-standard"]
for raw in subprocess.check_output(file_args).split(b"\0"):
    if raw:
        p=Path(raw.decode());counts["tracked_files"]+=1
        if p.is_file(): inspect(p.read_bytes(),str(p),"tracked")
if args.history:
    entries=subprocess.check_output(["git","rev-list","--objects","--all"]).decode().splitlines()
    batch=subprocess.Popen(["git","cat-file","--batch"],stdin=subprocess.PIPE,stdout=subprocess.PIPE)
    for entry in entries:
        oid,_,path=entry.partition(" ")
        batch.stdin.write((oid+"\n").encode());batch.stdin.flush()
        header=batch.stdout.readline().split();size=int(header[2]);data=batch.stdout.read(size);batch.stdout.read(1)
        if header[1]==b"blob":
            counts["history_blobs"]+=1;inspect(data,oid[:12]+":"+path,"history")
    batch.stdin.close();batch.wait()
for name in args.artifact:
    with zipfile.ZipFile(name) as z:
        for entry in z.infolist():
            if not entry.is_dir(): counts["artifact_entries"]+=1;inspect(z.read(entry),name+":"+entry.filename,"artifact")
for directory in args.directory:
    for p in Path(directory).rglob("*"):
        if p.is_file(): counts["intermediate_files"]+=1;inspect(p.read_bytes(),str(p),"intermediate")
print(json.dumps({"counts":counts,"prefix_occurrences":prefix_counts,"findings":findings},indent=2))
raise SystemExit(2 if any(f["classification"]=="REVIEW REQUIRED" for f in findings) else 0)
