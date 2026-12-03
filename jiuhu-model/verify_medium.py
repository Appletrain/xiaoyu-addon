import os, json, sys, time
import av
import numpy as np
from faster_whisper import WhisperModel

ROOT = r"D:\git mod\TouhouLittleMaid-1.20\TouhouLittleMaid-1.20\src\main\resources\assets\touhou_little_maid\tlm_custom_pack\touhou_little_maid-1.0.0\assets\littlemaid_peco\sounds"
OUT = r"E:\yuanma\jiuhu-model\peco_transcript_medium.jsonl"

# 入选台词用 medium 模型复核一遍（small 有听错），结果写另一个文件，不改原 JSONL
FILES = [
    "maid/environment/night1.ogg", "maid/environment/night9.ogg", "maid/environment/night10.ogg",
    "maid/environment/morning7.ogg",
    "maid/mode/feed1.ogg", "maid/mode/feed10.ogg", "maid/mode/feed11.ogg",
    "maid/ai/tamed1.ogg", "maid/ai/tamed2.ogg", "maid/ai/tamed5.ogg", "maid/ai/tamed10.ogg",
    "maid/mode/idle15.ogg", "maid/mode/idle19.ogg", "maid/mode/idle23.ogg", "maid/mode/idle29.ogg",
    "maid/mode/idle35.ogg", "maid/mode/idle62.ogg", "maid/mode/idle66.ogg",
    "maid/mode/idle68.ogg", "maid/mode/idle77.ogg",
    "maid/ai/find_target8.ogg",
    "maid/ai/death4.ogg", "maid/ai/death7.ogg", "maid/ai/death12.ogg", "maid/ai/death13.ogg",
    "maid/ai/death17.ogg", "maid/ai/death21.ogg",
]


def load16k(path):
    with av.open(path) as c:
        s = c.streams.audio[0]
        rs = av.AudioResampler(format="fltp", layout="mono", rate=16000)
        chunks = []
        for frame in c.decode(s):
            for f in rs.resample(frame):
                chunks.append(f.to_ndarray().reshape(-1))
        for f in rs.resample(None):
            chunks.append(f.to_ndarray().reshape(-1))
    return np.concatenate(chunks).astype(np.float32) if chunks else np.zeros(0, dtype=np.float32)


model = WhisperModel("medium", device="cpu", compute_type="int8", download_root=r"E:\yuanma\jiuhu-model\_models")
print("loaded medium", flush=True)

with open(OUT, "w", encoding="utf-8") as out:
    for i, rel in enumerate(FILES):
        p = os.path.join(ROOT, rel.replace("/", os.sep))
        t0 = time.time()
        try:
            audio = load16k(p)
            segs, _ = model.transcribe(audio, language="ja", beam_size=5, vad_filter=False,
                                       condition_on_previous_text=False)
            text = "".join(s.text for s in segs).strip()
        except Exception as e:
            text = "ERR:" + str(e)
        rec = {"file": rel, "text": text}
        out.write(json.dumps(rec, ensure_ascii=False) + "\n")
        out.flush()
        print(f"[{i+1}/{len(FILES)}] {rel} ({time.time()-t0:.1f}s)", flush=True)
