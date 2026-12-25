#!/usr/bin/env python3
"""Experimental patches against one exact APK. No claim of seamless playback."""
import hashlib, pathlib, re, subprocess, sys, tempfile, zipfile
SHA = "61761f1498e6e8adc728cce573189e89d0a8def85f8a6ef630f839ff46908ce4"
def replace_once(path, old, new):
    text = path.read_text()
    if text.count(old) != 1:
        raise RuntimeError(f"Unexpected original instructions: {path.name}")
    path.write_text(text.replace(old,new,1))
def main():
    source, target = map(pathlib.Path, sys.argv[1:3])
    if hashlib.sha256(source.read_bytes()).hexdigest() != SHA:
        raise RuntimeError("Original APK SHA-256 mismatch; re-analyze before patching")
    with tempfile.TemporaryDirectory() as d:
        d=pathlib.Path(d)
        with zipfile.ZipFile(source) as z:
            (d/"classes.dex").write_bytes(z.read("classes.dex"))
        subprocess.run(["baksmali","d",str(d/"classes.dex"),"-o",str(d/"smali")],check=True)
        p=d/"smali"
        # Retain original buffer/network checks and two-minute prepared-source TTL.
        replace_once(p/"H/l.smali","const v9, 0x46ea6000    # 30000.0f","const v9, 0x47afc800    # 90000.0f")
        # Raise fast-network warmup range from 1 MiB to 4 MiB; still under the original 8 MiB request limit.
        replace_once(p/"M0/C7.smali","const/high16 v0, 0x100000\n\n    goto :goto_4fb","const/high16 v0, 0x400000\n\n    goto :goto_4fb")
        replace_once(p/"O0/w3.smali","const/high16 v1, 0x100000\n\n    invoke-static {p1, v0, v1}, LM1/g;->k(III)I","const/high16 v1, 0x400000\n\n    invoke-static {p1, v0, v1}, LM1/g;->k(III)I")
        subprocess.run(["smali","a",str(p),"-o",str(d/"patched.dex")],check=True)
        with zipfile.ZipFile(source) as src, zipfile.ZipFile(target,"w") as dst:
            for entry in src.infolist():
                name=entry.filename
                if name.startswith("META-INF/") and name.upper().endswith((".SF",".RSA",".DSA",".EC","MANIFEST.MF")): continue
                data=(d/"patched.dex").read_bytes() if name=="classes.dex" else src.read(name)
                dst.writestr(entry,data)
    print("Wrote experimental prefetch-only APK (unsigned):", target)
if __name__=="__main__": main()
