import os, pathlib, hashlib, json, urllib.request, time, tempfile
import http.client
import numpy as np
import sherpa_onnx
import soundfile as sf

root=pathlib.Path("android/app/src/main/assets/neural")
root.mkdir(parents=True,exist_ok=True)
model=pathlib.Path(tempfile.gettempdir()) / "alex-supertonic"
model.mkdir(exist_ok=True)
base="https://huggingface.co/csukuangfj2/sherpa-onnx-supertonic-3-tts-int8-2026-05-11/resolve/cca5a0e6c96e1d2c720986bf7e75fcc81dee3ae4/"
files=["duration_predictor.int8.onnx","text_encoder.int8.onnx","vector_estimator.int8.onnx","vocoder.int8.onnx","tts.json","unicode_indexer.bin","voice.bin"]
def fetch(name):
    import shutil, subprocess
    target = model / name
    receipt = model / (name + ".verified.json")
    partial = model / (name + ".part")
    def describe(path):
        digest = hashlib.sha256()
        with path.open("rb") as stream:
            for chunk in iter(lambda: stream.read(1024 * 1024), b""):
                digest.update(chunk)
        return {"name": name, "size": path.stat().st_size, "sha": digest.hexdigest()}
    # Only reuse downloads from this exact pinned model revision.
    if target.is_file() and receipt.is_file():
        try:
            entry = describe(target)
            if entry["size"] > 0 and json.loads(receipt.read_text(encoding="utf-8")) == {"url": base + name, "entry": entry}:
                print(f"Cached: {name}", flush=True)
                return entry
        except (OSError, ValueError):
            pass
    url = base + name
    def python_download():
        # urllib honors the Windows Internet Settings proxy and HTTPS_PROXY.
        req = urllib.request.Request(url, headers={"User-Agent": "ALEX-PRO-LocalBuild/1.0"})
        with urllib.request.urlopen(req, timeout=60) as response, partial.open("wb") as out:
            shutil.copyfileobj(response, out, length=1024 * 1024)
            expected = response.headers.get("Content-Length")
            if expected and out.tell() != int(expected):
                raise OSError("Incomplete download")
    def curl_download():
        subprocess.run(["curl.exe" if os.name == "nt" else "curl", "--http1.1",
                        "--connect-timeout", "30", "--max-time", "180", "--retry", "1",
                        "-fLsS", url, "-o", str(partial)], check=True)
    def windows_download():
        env = os.environ.copy()
        env["ALEX_MODEL_URL"] = url
        env["ALEX_MODEL_OUT"] = str(partial)
        subprocess.run(["powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
                        "$ErrorActionPreference='Stop'; "
                        "[Net.ServicePointManager]::SecurityProtocol=[Net.SecurityProtocolType]::Tls12; "
                        "Invoke-WebRequest -UseBasicParsing -Uri $env:ALEX_MODEL_URL -OutFile $env:ALEX_MODEL_OUT -TimeoutSec 180"],
                       env=env, check=True, timeout=240)
    methods = [("Python HTTPS", python_download), ("curl HTTP/1.1", curl_download)]
    if os.name == "nt":
        methods.append(("Windows HTTPS", windows_download))
    errors = []
    for label, download in methods:
        try:
            partial.unlink(missing_ok=True)
            print(f"Downloading {name} via {label}", flush=True)
            download()
            result = describe(partial)
            if not 0 < result["size"] < 200_000_000:
                raise OSError("Unexpected file size")
            # Refuse HTML error pages and Git LFS pointer text.
            with partial.open("rb") as stream:
                prefix = stream.read(256).lstrip().lower()
            if prefix.startswith((b"<!doctype html", b"<html", b"version https://git-lfs.github.com/spec/")):
                raise OSError("Response is not model data")
            partial.replace(target)
            receipt.write_text(json.dumps({"url": url, "entry": result}), encoding="utf-8")
            print(f"Downloaded {name}: {result['size']} bytes", flush=True)
            return result
        except (OSError, ValueError, http.client.HTTPException, subprocess.SubprocessError) as exc:
            errors.append(f"{label}: {exc}")
            print(f"Download failed for {name}: {label}: {exc}", flush=True)
        finally:
            partial.unlink(missing_ok=True)
    raise RuntimeError(f"Unable to download {name}. Check Windows-wide VPN/proxy, including Hugging Face model storage. " + " | ".join(errors))

# Sequential requests avoid overloading VPN connections; successful downloads are cached.
entries = [fetch(name) for name in files]
assert 130_000_000 < sum(x["size"] for x in entries) < 160_000_000
(root/"manifest.json").write_text(json.dumps({"base":base,"files":entries}),encoding="utf-8")
fetch("LICENSE")
(root/"supertonic-LICENSE.txt").write_bytes((model/"LICENSE").read_bytes())
(root/"NOTICE.txt").write_text("Supertonic 3 © Supertone Inc. Neural synthesized voices. INT8 conversion by k2-fsa/sherpa-onnx. Model: https://huggingface.co/Supertone/supertonic-3. Usage is subject to the original model license. The voice samples here are machine-generated.",encoding="utf-8")
cfg=sherpa_onnx.OfflineTtsConfig(model=sherpa_onnx.OfflineTtsModelConfig(supertonic=sherpa_onnx.OfflineTtsSupertonicModelConfig(
    duration_predictor=str(model/files[0]),text_encoder=str(model/files[1]),vector_estimator=str(model/files[2]),vocoder=str(model/files[3]),
    tts_json=str(model/files[4]),unicode_indexer=str(model/files[5]),voice_style=str(model/files[6])),debug=False,num_threads=2,provider="cpu"))
assert cfg.validate()
tts=sherpa_onnx.OfflineTts(cfg)
(root/"voice.bin").write_bytes((model/"voice.bin").read_bytes())
sample="Привет! Я Алекс. Про! Чем могу вам помочь?"
for sid in range(10):
    g=sherpa_onnx.GenerationConfig()
    g.sid=sid
    g.num_steps=6
    g.speed=1.0
    g.extra={"lang":"ru"}
    start=time.monotonic()
    a=tts.generate(sample,g)
    x=np.asarray(a.samples,dtype=np.float32)
    print(f"Voice {sid}: rate={a.sample_rate}, samples={len(x)}, peak={np.max(np.abs(x)):.6f}",flush=True)
    assert 16000<=a.sample_rate<=48000 and .5<len(x)/a.sample_rate<20 and np.isfinite(x).all() and np.max(np.abs(x))>.005,(sid,a.sample_rate,len(x),float(np.max(np.abs(x))))
    sf.write(root/f"preview-{sid}.wav",x,a.sample_rate,subtype="PCM_16")
    print(f"PASS voice {sid}: {len(x)/a.sample_rate:.2f} s, peak {np.max(np.abs(x)):.3f}, synthesis {time.monotonic()-start:.2f} s",flush=True)
