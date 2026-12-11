# Reads English narration with Kokoro-82M (https://huggingface.co/hexgrad/Kokoro-82M), for Media Studio.
# Usage: kokoro_tts.py tasks.json   with tasks = [{"text", "voice", "speed", "out"}]
# Writes each "out" as a 24 kHz mono WAV and prints "done i/n" after each one. The model loads once per run.
import json
import sys
import warnings

warnings.filterwarnings("ignore")

import numpy as np
import soundfile as sf
from kokoro import KPipeline

tasks = json.load(open(sys.argv[1], encoding="utf-8"))
pipes = {}
for i, t in enumerate(tasks):
    voice = t["voice"]
    lang = voice[0]  # a = American English, b = British English
    if lang not in pipes:
        pipes[lang] = KPipeline(lang_code=lang, repo_id="hexgrad/Kokoro-82M")
    chunks = [np.asarray(a) for _, _, a in pipes[lang](t["text"], voice=voice, speed=float(t.get("speed", 1.0)))]
    audio = np.concatenate(chunks) if chunks else np.zeros(2400, dtype=np.float32)
    sf.write(t["out"], audio, 24000)
    print(f"done {i + 1}/{len(tasks)}", flush=True)
