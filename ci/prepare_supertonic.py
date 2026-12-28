import os, pathlib, hashlib, json, urllib.request, time, tempfile
from concurrent.futures import ThreadPoolExecutor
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
    import subprocess
    subprocess.run(["curl.exe" if os.name == "nt" else "curl","--retry","3","-fsSL",base+name,"-o",str(model/name)],check=True)
    b=(model/name).read_bytes()
    return {"name":name,"size":len(b),"sha":hashlib.sha256(b).hexdigest()}
with ThreadPoolExecutor(max_workers=4) as pool:
    entries=list(pool.map(fetch,files))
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
