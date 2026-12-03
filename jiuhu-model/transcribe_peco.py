import sys, os, json, glob, time, re

# 用 faster-whisper 转写车万女仆 littlemaid_peco 语音包，输出 JSONL（逐条落盘，便于中途查看）
# 用法: python transcribe_peco.py [类别前缀...]   例: python transcribe_peco.py ai/tamed environment/morning
# 注意: 本机 PyAV 19 与 faster-whisper 1.2.1 的 av.open(metadata_errors=...) 不兼容，所以自己用 av 解码成 16k 单声道再喂模型。

ROOT = r"D:\git mod\TouhouLittleMaid-1.20\TouhouLittleMaid-1.20\src\main\resources\assets\touhou_little_maid\tlm_custom_pack\touhou_little_maid-1.0.0\assets\littlemaid_peco\sounds"
OUT = r"E:\yuanma\jiuhu-model\peco_transcript.jsonl"

cats = sys.argv[1:]
allf = []
for p in glob.glob(os.path.join(ROOT, "**", "*.ogg"), recursive=True):
    rel = os.path.relpath(p, ROOT).replace("\\", "/")
    parts = rel.split("/")
    cat = parts[1] + "/" + re.sub(r"\d+\.ogg$", "", parts[2])  # rel 形如 maid/ai/death1.ogg
    if not cats or cat in cats:
        allf.append((rel, p))
allf.sort()

import av
import numpy as np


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
    if not chunks:
        return np.zeros(0, dtype=np.float32)
    return np.concatenate(chunks).astype(np.float32)


from faster_whisper import WhisperModel
model = WhisperModel("small", device="cpu", compute_type="int8", download_root=r"E:\yuanma\jiuhu-model\_models")

done = set()
if os.path.exists(OUT):
    for line in open(OUT, encoding="utf-8"):
        try:
            done.add(json.loads(line)["file"])
        except Exception:
            pass

print("files:", len(allf), "already done:", len(done), flush=True)

with open(OUT, "a", encoding="utf-8") as out:
    for i, (rel, path) in enumerate(allf):
        if rel in done:
            continue
        t0 = time.time()
        try:
            audio = load16k(path)
            dur = len(audio) / 16000.0
            segs, info = model.transcribe(audio, language="ja", beam_size=5, vad_filter=False,
                                          condition_on_previous_text=False)
            text = "".join(s.text for s in segs).strip()
        except Exception as e:
            text, dur = "ERR:" + str(e), 0
        rec = {"file": rel, "dur": round(dur, 2), "text": text}
        out.write(json.dumps(rec, ensure_ascii=False) + "\n")
        out.flush()
        print(f"[{i+1}/{len(allf)}] {rel} ({dur:.1f}s, {time.time()-t0:.1f}s) {text}", flush=True)
