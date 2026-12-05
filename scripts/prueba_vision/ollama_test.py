"""Misma imagen + prompt contra Ollama (/api/chat, sin streaming), varias semillas, con métricas.
Es un INDICIO de calidad: cambia runtime, cuantización, presupuesto de imagen y sampler respecto del teléfono.
uso: ollama_test.py MODELO IMAGEN CASO [--seeds 7,11,23] [--think] [--ctx 8192]"""
import argparse, base64, json, sys, time, urllib.request, os
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from prompts import SYSTEM, PROMPTS
ap = argparse.ArgumentParser(); ap.add_argument("model"); ap.add_argument("image"); ap.add_argument("case")
ap.add_argument("--seeds", default="7,11,23"); ap.add_argument("--think", action="store_true")
ap.add_argument("--ctx", type=int, default=8192)
ap.add_argument("--cpu", action="store_true", help="num_gpu=0: todo en CPU (evita Vulkan en la GPU integrada)")
a = ap.parse_args()
NS = 1e9

def chat(msgs, seed, num_predict=None):
    opts = {"num_ctx": a.ctx, "temperature": 0.45, "top_k": 40, "top_p": 0.9, "seed": seed}
    if num_predict: opts["num_predict"] = num_predict
    if a.cpu: opts["num_gpu"] = 0
    body = {"model": a.model, "messages": msgs, "stream": False, "think": a.think, "options": opts, "keep_alive": "10m"}
    req = urllib.request.Request("http://127.0.0.1:11434/api/chat", data=json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json"})
    t = time.time(); r = json.load(urllib.request.urlopen(req, timeout=3600)); return r, time.time() - t

def ptoks(r):  # tokens de prompt totales: evaluados + reutilizados de la caché
    return r.get("prompt_eval_count", 0) + (r.get("prompt_eval_cached_count") or 0)

img = base64.b64encode(open(a.image, "rb").read()).decode()
prompt = PROMPTS[a.case]
with_img = [{"role": "system", "content": SYSTEM}, {"role": "user", "content": prompt, "images": [img]}]
print(f"=== {a.model} caso={a.case} think={a.think} ctx={a.ctx} cpu={a.cpu}", flush=True)
for i, seed in enumerate(int(x) for x in a.seeds.split(",")):
    try:
        r, wall = chat(with_img, seed)
    except Exception as e:
        print(f"\n##### semilla {seed}: ERROR {e}", flush=True); continue
    pe, pd = r.get("prompt_eval_count", 0), r.get("prompt_eval_duration", 0) / NS
    ec, ed = r.get("eval_count", 0), r.get("eval_duration", 0) / NS
    print(f"\n##### semilla {seed}: carga={r.get('load_duration', 0) / NS:.1f}s prefill={pd:.1f}s "
          f"({pe} evaluados, {r.get('prompt_eval_cached_count') or 0} de caché) "
          f"decode={ed:.1f}s ({ec / max(ed, 1e-6):.1f} tok/s, {ec} tokens) total={wall:.1f}s fin={r.get('done_reason')}")
    th = r["message"].get("thinking")
    if th: print("--- RAZONAMIENTO ---\n" + th[:4000])
    print("--- RESPUESTA ---\n" + r["message"]["content"], flush=True)
    if i == 0:  # control sin imagen DESPUÉS (comparte prefijo; por eso se suman los cacheados)
        try:
            ctrl, _ = chat([{"role": "system", "content": SYSTEM}, {"role": "user", "content": prompt}], seed, num_predict=1)
            print(f"\n[tokens de prompt: con imagen {ptoks(r)} · sin imagen {ptoks(ctrl)} → imagen ≈ {ptoks(r) - ptoks(ctrl)} tokens]", flush=True)
        except Exception as e:
            print(f"\n[control sin imagen: ERROR {e}]", flush=True)
