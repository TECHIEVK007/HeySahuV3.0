"""Non-packaging release-intermediate checks; NOT an install/launch smoke test."""
from pathlib import Path
import hashlib, json, struct, xml.etree.ElementTree as ET
base=Path("app/build/intermediates")
manifest=next((base/"merged_manifests/release").rglob("AndroidManifest.xml"))
r=ET.parse(manifest).getroot();a="{http://schemas.android.com/apk/res/android}"
assert r.attrib["package"]=="ai.sahu.heysahu"
assert r.attrib[a+"versionName"]=="1.0.0" and r.attrib[a+"versionCode"]=="1"
app=r.find("application");assert app.get(a+"debuggable","false")=="false"
assert not any(p.get(a+"authorities","").endswith(".logs") for p in app.findall("provider"))
dexes=list((base/"dex/release/minifyReleaseWithR8").glob("*.dex"));assert dexes
markers=[b"Share test log", "cycle state \u25b8".encode("utf-8"), b"adb push ", b"Copy command", b"Debug: you can also copy models", b"final: ", b"suggesting: "]
for p in dexes:
    data=p.read_bytes()
    for marker in markers: assert marker not in data, (p.name,marker.decode())
assets=base/"assets/release/mergeReleaseAssets"
asset_count=0
for p in Path("app/src/main/assets").rglob("*"):
    if p.is_file():
        dest=assets/p.relative_to("app/src/main/assets")
        assert dest.is_file(),str(dest)
        assert hashlib.sha256(p.read_bytes()).digest()==hashlib.sha256(dest.read_bytes()).digest(),str(dest)
        asset_count+=1
assert asset_count>0
native=base/"merged_native_libs/release/mergeReleaseNativeLibs/out/lib"
required={"arm64-v8a":["libsherpa-onnx-jni.so","liblitertlm_jni.so"],"armeabi-v7a":["libsherpa-onnx-jni.so"],"x86_64":["libsherpa-onnx-jni.so","liblitertlm_jni.so"]}
for abi,names in required.items():
    for name in names: assert (native/abi/name).is_file(),abi+"/"+name
libraries=[]
for p in native.rglob("*.so"):
    b=p.read_bytes();assert b[:4]==b"\x7fELF"
    is64=b[4]==2;endian="<" if b[5]==1 else ">"
    phoff=struct.unpack_from(endian+("Q" if is64 else "I"),b,32 if is64 else 28)[0]
    entsize,num=struct.unpack_from(endian+"HH",b,54 if is64 else 42)
    aligns=[]
    for i in range(num):
        off=phoff+i*entsize
        if struct.unpack_from(endian+"I",b,off)[0]==1:
            aligns.append(struct.unpack_from(endian+("Q" if is64 else "I"),b,off+(48 if is64 else 28))[0])
    libraries.append({"file":str(p.relative_to(native)),"bytes":len(b),"load_segment_alignments":aligns})
print(json.dumps({"manifest":"release identity/version verified; non-debuggable; no diagnostic provider","permissions":sorted(p.get(a+"name") for p in r.findall("uses-permission")),"dex_bytes":sum(p.stat().st_size for p in dexes),"debug_markers_absent":[m.decode() for m in markers],"model_asset_files_verified":asset_count,"native_libraries":libraries,"limitation":"Intermediate checks only: no signed APK/AAB or installation proof. ELF p_align does not establish APK ZIP alignment."},indent=2))
