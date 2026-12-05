"""Prueba de visión con LiteRT-LM en la PC (CPU): imagen + pregunta en una sola consulta.
uso: vision_test.py MODELO IMAGEN --case hemograma|rx [--budget 280|560|1120] [--threads 10] [--think] [--card]
--card: prompt y sampler de la ficha de MedGemma 2 (sin system prompt, "Describe this X-ray", temperatura 1,0,
top-p 0,95, top-k 64)."""
import argparse, json, time, os
import litert_lm as L, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from prompts import SYSTEM, PROMPTS

ap = argparse.ArgumentParser()
ap.add_argument("model"); ap.add_argument("image")
ap.add_argument("--budget", type=int, default=280)  # Gemma 4 bundle: máx 280; MedGemma 2: 280/560/1120
ap.add_argument("--threads", type=int, default=10)
ap.add_argument("--max-tokens", type=int, default=4096)
ap.add_argument("--think", action="store_true")
ap.add_argument("--case", default="hemograma")
ap.add_argument("--seed", type=int, default=7)
ap.add_argument("--card", action="store_true")
a = ap.parse_args()
try: L.set_min_log_severity(L.LogSeverity.ERROR)
except Exception: pass

def text_of(msg):
    if isinstance(msg, dict):
        parts = msg.get("content", [])
        if isinstance(parts, str): return parts, ""
        t = "".join(p.get("text", "") for p in parts if isinstance(p, dict))
        th = (msg.get("channels") or {}).get("thought", "")
        return t, th if isinstance(th, str) else json.dumps(th, ensure_ascii=False)
    c = getattr(msg, "contents", None) or getattr(msg, "content", None)
    if c is not None:
        return "".join(getattr(x, "text", "") for x in c), ""
    return str(msg), ""

cache = os.environ.get("LRT_CACHE", "/tmp/lrtcache-midoc"); os.makedirs(cache, exist_ok=True)
t0 = time.time()
eng = L.Engine(a.model, backend=L.Backend.CPU(thread_count=a.threads), vision_backend=L.Backend.CPU(thread_count=a.threads),
               max_num_tokens=a.max_tokens, max_num_images=1, cache_dir=cache, max_vision_tokens_per_image=a.budget)
t_load = time.time() - t0
if a.card:
    system, prompt = None, "Describe this X-ray"
    sampler = L.SamplerConfig(top_k=64, top_p=0.95, temperature=1.0, seed=a.seed)
else:
    system, prompt = SYSTEM, PROMPTS[a.case]
    sampler = L.SamplerConfig(top_k=40, top_p=0.9, temperature=0.45, seed=a.seed)
conv = eng.create_conversation(system_message=system,
                               sampler_config=sampler,
                               thinking_config=L.ThinkingConfig(enable_thinking=a.think),
                               visual_token_budget=a.budget)
img = open(a.image, "rb").read()
msg = L.Message.user(L.Contents.of(L.Content.ImageBytes(img), prompt))
t1 = time.time(); first = None; out = []; think = []; n = 0
for chunk in conv.send_message_async(msg, repetition_penalty_config=None):
    d = chunk.to_json() if hasattr(chunk, "to_json") else chunk
    t, th = text_of(d)
    if (t or th) and first is None: first = time.time() - t1
    if t: out.append(t); n += 1
    if th: think.append(th)
total = time.time() - t1
ans = "".join(out)
print(f"=== caso={a.case} card={a.card} seed={a.seed} budget={a.budget} threads={a.threads} think={a.think}")
print(f"carga={t_load:.1f}s  primer_token={first:.1f}s  total={total:.1f}s  chunks={n}  chars={len(ans)}  "
      f"decode≈{n / max(total - (first or 0), 1e-6):.1f} chunks/s")
if think: print("--- THINK ---\n" + "".join(think)[:3000])
print("--- RESPUESTA ---\n" + ans)
