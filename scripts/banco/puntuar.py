"""Resume un results.jsonl del banco (BenchActivity) y puntúa la prueba de dígitos.

uso: python3 -I puntuar.py RESULTS.jsonl [--expected plan/digits_expected.json] [--answers]

Dígitos: cada línea esperada es "N. ETIQUETA VALOR"; en la respuesta se busca la línea con el mismo N
(se ignoran **, `, viñetas y espacios de más) y se compara el valor carácter por carácter.
"""
import argparse, json, os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
ap = argparse.ArgumentParser()
ap.add_argument("results")
ap.add_argument("--expected", default=os.path.join(HERE, "plan", "digits_expected.json"))
ap.add_argument("--answers", action="store_true", help="imprime las respuestas completas de imagen")
a = ap.parse_args()

expected = {e["n"]: (e["kind"], e["value"]) for e in json.load(open(a.expected, encoding="utf-8"))}
rows = [json.loads(l) for l in open(a.results, encoding="utf-8") if l.strip()]
LINE = re.compile(r"^\s*(?:[-*•]\s*)?(\d+)\s*[.)]\s*(DNI|Registro|Valor)\s*:?\s*(\S+)\s*$", re.I)


def score_digits(answer):
    got = {}
    for raw in answer.splitlines():
        m = LINE.match(raw.replace("**", "").replace("`", ""))
        if m:
            got.setdefault(int(m.group(1)), (m.group(2), m.group(3).rstrip(".;")))
    ok, bad, missing = 0, [], []
    for n, (kind, val) in expected.items():
        if n not in got:
            missing.append(n)
        elif got[n][1] == val:
            ok += 1
        else:
            bad.append(f"#{n} {val}→{got[n][1]}")
    extra = sorted(set(got) - set(expected))
    return ok, bad, missing, extra


KEYS = {
    "hemograma": [("Hb/anemia", r"anemia"), ("VCM/microcit", r"\bVCM\b|microc"), ("ferritina", r"ferritina"),
                  ("ferropenia", r"ferrop|d[eé]ficit de hierro|hierro"), ("glucemia/HbA1c", r"glucemia|HbA1c|hemoglobina glicosilada"),
                  ("diabetes", r"diabet"), ("LDL", r"\bLDL\b|colesterol")],
}

# Radiografía: la neumonía hay que AFIRMARLA. "No se observan consolidaciones" es un informe normal, o sea un
# falso negativo. Se mira cada oración: un hallazgo cuenta si no tiene una negación antes, en la misma oración.
POS = r"neumon|consolid|opacid|infiltrad|pneumon|opacit|infiltrat|airspace"
NEG = (r"\b(no|sin|ni|not|without|negative|nor)\b|no se (observan|aprecian|identifican|evidencian)|"
       r"no hay|no evidence|libre de|clear")


def rx_verdict(ans):
    pos = []
    for sent in re.split(r"[.\n;:]", ans.lower()):
        for m in re.finditer(POS, sent):
            if not re.search(NEG, sent[:m.start()]):
                pos.append(sent.strip())
                break
    if not pos:
        return "NORMAL (falso negativo)"
    txt = " ".join(pos)
    lado = ("derecha" if re.search(r"derech|right", txt) else "") + \
           ("+izquierda" if re.search(r"izquierd|left", txt) else "")
    zona = ", ".join(z for z, rx in (("lób. medio", r"l[oó]bulo medio|middle lobe|\bml\b|rml"),
                                     ("lób. inferior", r"l[oó]bulo inferior|lower lobe|rll"),
                                     ("base", r"\bbas(e|al)|\bbases\b")) if re.search(rx, txt))
    der = " · menciona derrame" if re.search(r"derrame|effusion", ans.lower()) and not re.search(
        r"(no|sin|without|no evidence of)[^.\n]{0,40}(derrame|effusion)", ans.lower()) else ""
    return f"PATOLÓGICA {lado or 'sin lado'} ({zona or 'sin zona'}){der}"

print(f"{'cfg':4} {'test':13} {'ok':3} {'carga':>6} {'TTFT':>6} {'prefill':>13} {'decode':>12} {'ctx':>5} {'VmHWM':>8} {'gráf':>6} {'°C':>9}  resultado")
for r in rows:
    c = r.get("cfg", {})
    tag, test = c.get("tag", "?"), r.get("test", "?")
    b = r.get("bench") or {}
    mem = r.get("mem") or {}
    hwm = mem.get("VmHWM", "").replace(" kB", "")
    hwm = f"{int(hwm) / 1024 / 1024:.2f}G" if hwm.isdigit() else "-"
    gr = mem.get("summary.graphics")
    gr = f"{int(gr) / 1024 / 1024:.2f}G" if gr and str(gr).isdigit() else "-"
    pre = f"{b.get('prefill_tokens', '-')}@{b.get('prefill_tps', 0):.0f}/s" if b else "-"
    dec = f"{b.get('decode_tokens', '-')}@{b.get('decode_tps', 0):.1f}/s" if b else "-"
    ttft = r.get("ttft_s")
    ttft = f"{ttft:.2f}" if isinstance(ttft, (int, float)) else "-"
    temps = f"{r.get('batt_temp_c_start', '-')}→{r.get('batt_temp_c_end', '-')}"
    load = c.get("load_s")
    load = f"{load:.1f}" if isinstance(load, (int, float)) else "-"
    ans = r.get("answer", "")
    if test.startswith("digits"):
        ok, bad, missing, extra = score_digits(ans)
        res = f"{ok}/{len(expected)} exactos" + (f" · MAL: {', '.join(bad)}" if bad else "") + \
              (f" · faltan {missing}" if missing else "") + (f" · sobran {extra}" if extra else "")
    elif test.startswith("rx"):
        res = f"{rx_verdict(ans)} · {len(ans)} chars"
    elif test.startswith("normal"):
        v = rx_verdict(ans)
        res = ("NORMAL (correcto)" if v.startswith("NORMAL") else f"{v} → FALSO POSITIVO") + f" · {len(ans)} chars"
    elif test in KEYS:
        hits = [k for k, rx in KEYS[test] if re.search(rx, ans, re.I)]
        res = f"menciona: {', '.join(hits) or '—'} · {len(ans)} chars"
    else:
        res = r.get("error", "")
    if r.get("thought_chars"):
        res += f" · razonamiento {r['thought_chars']} chars"
    if not r.get("ok", False):
        res = f"FALLÓ: {r.get('error', '')} " + res
    print(f"{tag:4} {test:13} {('sí' if r.get('ok') else 'NO'):3} {load:>6} {ttft:>6} {pre:>13} {dec:>12} "
          f"{str(r.get('context_tokens', '-')):>5} {hwm:>8} {gr:>6} {temps:>9}  {res}")

# Pruebas de varios turnos: una línea por turno (contexto, tiempos, razonamiento y veredicto si hay radiografía).
for r in rows:
    for t in r.get("turns") or []:
        b = t.get("bench") or {}
        v = rx_verdict(t.get("answer", "")) if "rx" in t.get("image", "") else ""
        if t.get("n", 0) == 1 or not t.get("ok") or t.get("image") or len(r["turns"]) < 12 or t is r["turns"][-1]:
            print(f"   {r.get('cfg', {}).get('tag', '?'):4} {r.get('test'):12} turno {t.get('n'):>2} "
                  f"img={t.get('image') or '-':14} think={t.get('think')!s:5} ok={t.get('ok')!s:5} "
                  f"ctx={t.get('context_tokens')!s:>5} total={t.get('total_s', 0):.1f}s "
                  f"ttft={t.get('ttft_any_s') or 0:.1f}s pre={b.get('prefill_tokens', '-')} dec={b.get('decode_tokens', '-')} "
                  f"raz={t.get('thought_chars', 0)} resp={len(t.get('answer', ''))} {v} {t.get('error', '')}")

if a.answers:
    for r in rows:
        if r.get("test") in KEYS or r.get("test", "").startswith("rx") or (r.get("test", "").startswith("digits") and score_digits(r.get("answer", ""))[0] < len(expected)):
            print(f"\n===== {r.get('cfg', {}).get('tag')} · {r.get('test')}\n{r.get('answer', '')}")
