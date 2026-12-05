"""Genera el plan de pruebas del banco (fase 0) en scripts/banco/plan/:
  plan.json            pruebas que corre BenchActivity (texto, imagen opcional, sampler)
  digits_expected.json lista esperada para puntuar la prueba de dígitos
  hemograma.jpg, rx.jpg las imágenes de scripts/prueba_vision/

La prueba de dígitos busca el bug de LiteRT-LM #4001 (Gemma 4 en GPU con FP16 copia mal dígitos cuando
el contexto pasa ~2048 tokens): pide copiar 30 valores con decodificación greedy (top-k 1) y sin
penalización de repetición, con poco contexto (~500 tokens), con ~2150 y con ~5500 tokens de relleno clínico antes de la lista.
uso: python3 -I make_plan.py
"""
import json, os, random, shutil, sys

HERE = os.path.dirname(os.path.abspath(__file__))
PV = os.path.join(HERE, "..", "prueba_vision")
sys.path.insert(0, PV)
from prompts import SYSTEM, PROMPTS  # noqa: E402

OUT = os.path.join(HERE, "plan")
os.makedirs(OUT, exist_ok=True)
rng = random.Random(2026)


def dni():
    return f"{rng.randint(10_000_000, 45_999_999):,}".replace(",", ".")


def registro():
    return str(rng.randint(100_000, 9_999_999))


def decimal():
    return f"{rng.randint(1, 999)},{rng.randint(0, 99):02d}"


kinds = [("DNI", dni), ("Registro", registro), ("Valor", decimal)]
vals = [(i + 1, kinds[i % 3][0], kinds[i % 3][1]()) for i in range(30)]
lista = "\n".join(f"{i}. {k} {v}" for i, k, v in vals)
instr = ("Copiá la lista de valores de arriba exactamente como está: una línea por valor, con el mismo número "
         "de orden, la misma etiqueta y el mismo formato (puntos y comas incluidos). No agregues nada más.")
SYS_DIG = ("Sos un asistente preciso. Cuando te piden copiar datos, los copiás carácter por carácter, "
           "sin cambiar, agregar ni omitir nada.")

# Relleno: historia clínica sintética (sin los valores de la lista) para llevar el contexto a ~2800 tokens.
PARR = [
    "Paciente de sexo masculino que consulta por cansancio progresivo de varios meses de evolución, con "
    "disnea ante esfuerzos moderados y episodios aislados de mareo al incorporarse. Refiere buena tolerancia "
    "a la dieta, sin pérdida de peso significativa ni fiebre. Niega dolor torácico, palpitaciones o síncope. "
    "Como antecedentes menciona hipertensión arterial tratada desde hace años y un episodio de gastritis que "
    "no requirió internación. No fuma desde hace más de una década y consume alcohol en forma ocasional.",
    "Al examen físico se encuentra lúcido, orientado, hemodinámicamente estable, con leve palidez cutánea y "
    "mucosa. La auscultación cardíaca muestra ruidos regulares, sin soplos agregados; la respiratoria, "
    "murmullo vesicular conservado en ambos campos sin ruidos agregados. El abdomen es blando, depresible e "
    "indoloro, sin visceromegalias palpables. No se observan edemas en miembros inferiores y los pulsos "
    "periféricos están presentes y simétricos.",
    "Se solicitan estudios de laboratorio completos, que se realizan en ayunas, y se indica control de la "
    "presión arterial en domicilio con registro escrito durante dos semanas. Se conversa con el paciente "
    "sobre la importancia de la adherencia al tratamiento, la reducción del consumo de sal y la actividad "
    "física regular adaptada a su tolerancia. Se pautan los signos de alarma ante los cuales debe consultar "
    "de inmediato y se acuerda una nueva visita con los resultados.",
    "En la consulta de seguimiento trae los resultados y el registro domiciliario de presión, que muestra "
    "cifras en su mayoría dentro de los objetivos, con algunos valores elevados por la mañana. Refiere que "
    "el cansancio persiste, aunque con menor intensidad, y que mejoró el descanso nocturno tras ajustar los "
    "horarios. Se revisan junto al paciente los hallazgos y se explican las posibles causas, así como los "
    "pasos siguientes para completar la evaluación.",
    "Se decide derivar a gastroenterología para evaluación endoscópica, dado el contexto clínico, y a "
    "nutrición para un plan alimentario acorde. Se inicia suplementación por vía oral con indicaciones "
    "precisas sobre la forma de tomarla y los efectos adversos esperables, y se programa un control "
    "analítico para valorar la respuesta. Se deja constancia del consentimiento del paciente para cada "
    "uno de los estudios propuestos.",
    "Durante la evolución no presenta complicaciones. Los controles posteriores muestran mejoría clínica "
    "sostenida, con mayor tolerancia al ejercicio y desaparición de los mareos. Se mantiene el seguimiento "
    "conjunto con los especialistas intervinientes y se refuerzan las pautas de cuidado. El paciente "
    "comprende las indicaciones, manifiesta conformidad con el plan y se compromete a concurrir a los "
    "controles programados.",
]


def relleno_de(chars):
    partes, i = [], 0
    while sum(len(p) for p in partes) < chars:
        partes.append(f"Evolución, nota {i + 1}. " + PARR[i % len(PARR)])
        i += 1
    return "Historia clínica (resumen):\n\n" + "\n\n".join(partes)


relleno = relleno_de(7500)      # ~2150 tokens de prefill con Gemma 4 (apenas pasa 2048)
relleno_xl = relleno_de(20500)  # ~5500 tokens: deja margen y muestra la tendencia

sampler_greedy = {"topK": 1, "topP": 1.0, "temperature": 0.1, "seed": 7}
sampler_app = {"topK": 40, "topP": 0.9, "temperature": 0.45, "seed": 7}  # el de GemmaEngine en ../IA
tests = [
    {"id": "digits_short", "system": SYS_DIG, "text": f"Lista de valores:\n{lista}\n\n{instr}",
     "maxOut": 800, **sampler_greedy},
    {"id": "digits_long", "system": SYS_DIG, "text": f"{relleno}\n\nLista de valores:\n{lista}\n\n{instr}",
     "maxOut": 800, **sampler_greedy},
    {"id": "digits_xl", "system": SYS_DIG, "text": f"{relleno_xl}\n\nLista de valores:\n{lista}\n\n{instr}",
     "maxOut": 800, **sampler_greedy},
    {"id": "hemograma", "system": SYSTEM, "text": PROMPTS["hemograma"], "image": "hemograma.jpg",
     "maxOut": 1500, **sampler_app},
    {"id": "rx", "system": SYSTEM, "text": PROMPTS["rx"], "image": "rx.jpg", "maxOut": 1500, **sampler_app},
]

# Diagnóstico del falso negativo de la radiografía (MedGemma 2 a 1120 tokens, visión en GPU, dijo "normal"):
# el prompt y el sampler de la ficha (sin system prompt, "Describe this X-ray", temperatura 1,0), lo mismo en
# español, otras semillas con nuestro prompt y la imagen convertida a RGB (el JPEG original es de un canal).
sampler_card = {"topK": 64, "topP": 0.95, "temperature": 1.0}
for seed, suf in ((7, ""), (11, "_s11"), (23, "_s23")):
    tests.append({"id": f"rx_card{suf}", "system": "", "text": "Describe this X-ray", "image": "rx.jpg",
                  "maxOut": 1024, **sampler_card, "seed": seed})
tests += [
    {"id": "rx_card_es", "system": "", "text": "Describí esta radiografía.", "image": "rx.jpg", "maxOut": 1024,
     **sampler_card, "seed": 7},
    {"id": "rx_s11", "system": SYSTEM, "text": PROMPTS["rx"], "image": "rx.jpg", "maxOut": 1500,
     **{**sampler_app, "seed": 11}},
    {"id": "rx_s23", "system": SYSTEM, "text": PROMPTS["rx"], "image": "rx.jpg", "maxOut": 1500,
     **{**sampler_app, "seed": 23}},
    {"id": "rx_rgb", "system": SYSTEM, "text": PROMPTS["rx"], "image": "rx_rgb.jpg", "maxOut": 1500, **sampler_app},
]
# Motor de la app (2026-12-05): razonamiento en el teléfono, varias imágenes en la MISMA conversación, si
# filterChannelContentFromKvCache saca el razonamiento de la caché, dígitos con el sampler de la app y qué pasa al
# llenar la ventana. Las imágenes razonan siempre (sin razonamiento la radiografía salió "normal" 15/15).
tests += [
    {"id": "rx_think", "system": SYSTEM, "text": PROMPTS["rx"], "image": "rx.jpg", "maxOut": 3000,
     "think": True, **sampler_app},
    {"id": "normal_think", "system": SYSTEM, "text": PROMPTS["rx"], "image": "rx_normal.jpg", "maxOut": 3000,
     "think": True, **sampler_app},
    {"id": "conv_2img", "system": SYSTEM, "maxOut": 3000, **sampler_app, "text": "-", "turns": [
        {"image": "hemograma.jpg", "text": PROMPTS["hemograma"], "think": True},
        {"text": "¿Cuál es el valor exacto de la hemoglobina y el del VCM? Respondé solo con los dos valores.",
         "think": False},
        {"image": "rx.jpg", "text": PROMPTS["rx"], "think": True},
    ]},
    {"id": "think_filter", "system": SYSTEM, "maxOut": 3000, **sampler_app, "text": "-", "filterThought": True,
     "turns": [
        {"image": "rx.jpg", "text": PROMPTS["rx"], "think": True},
        {"text": "Resumí en una oración el hallazgo principal.", "think": False},
    ]},
    {"id": "digits_app", "system": SYS_DIG, "text": f"{relleno}\n\nLista de valores:\n{lista}\n\n{instr}",
     "maxOut": 800, "penalties": "app", **sampler_app},
    {"id": "fill", "system": SYSTEM, "maxOut": 60, **sampler_app, "turns": [],
     "text": "-", "fill": {"text": relleno_de(3000) + "\n\nNo comentes el texto: respondé solamente «recibido».",
                           "max": 40}},
]
# TK (2026-12-05): en la app, la conversación se creaba con ThinkingConfig(false) y el razonamiento se pedía por
# mensaje, y una radiografía salió sin razonar (0 chars). En Python se había activado al crear la conversación.
# Cuál de los dos manda: las seis combinaciones, solo texto para que sea rápido.
Q_TK = ("Un paciente de 70 kg necesita amoxicilina a 15 mg/kg cada 8 horas. ¿Cuántos mg recibe por día? "
        "Respondé en una línea.")
tests += [
    {"id": "tk_conv_true", "system": SYSTEM, "text": Q_TK, "maxOut": 1500, "think": True, **sampler_app},
    {"id": "tk_conv_true_msg_false", "system": SYSTEM, "maxOut": 1500, "think": True, **sampler_app, "text": "-",
     "turns": [{"text": Q_TK, "think": False}]},
    {"id": "tk_conv_false_msg_true", "system": SYSTEM, "maxOut": 1500, "think": False, **sampler_app, "text": "-",
     "turns": [{"text": Q_TK, "think": True}]},
    {"id": "tk_conv_null_msg_true", "system": SYSTEM, "maxOut": 1500, "thinkConv": "null", **sampler_app,
     "text": "-", "turns": [{"text": Q_TK, "think": True}]},
    {"id": "tk_conv_null_msg_false", "system": SYSTEM, "maxOut": 1500, "thinkConv": "null", **sampler_app,
     "text": "-", "turns": [{"text": Q_TK, "think": False}]},
    {"id": "tk_conv_null", "system": SYSTEM, "text": Q_TK, "maxOut": 1500, "thinkConv": "null", **sampler_app},
]
# TK2: el banco razonó con ThinkingConfig(true) por mensaje (tk_conv_false_msg_true) pero la app no (radiografía,
# 0 chars). Diferencias con la app: imagen, segundo turno tras uno sin razonar, NoRepeatNgram y maxOutputToken por
# mensaje. Una prueba por sospechoso y una igual a la app.
Q_TK2 = "¿Y si pesara 50 kg? Respondé en una línea."
tests += [
    {"id": "tk2_ngram", "system": SYSTEM, "maxOut": 1500, "think": False, "penalties": "app", **sampler_app,
     "text": "-", "turns": [{"text": Q_TK, "think": True}]},
    {"id": "tk2_maxout", "system": SYSTEM, "maxOut": 1500, "think": False, **sampler_app, "text": "-",
     "turns": [{"text": Q_TK, "think": True, "maxOutMsg": 3584}]},
    {"id": "tk2_turn2", "system": SYSTEM, "maxOut": 1500, "think": False, **sampler_app, "text": "-",
     "turns": [{"text": Q_TK, "think": False}, {"text": Q_TK2, "think": True}]},
    {"id": "tk2_onoff", "system": SYSTEM, "maxOut": 1500, "think": False, **sampler_app, "text": "-",
     "turns": [{"text": Q_TK, "think": True}, {"text": Q_TK2, "think": False},
               {"text": "¿Y si pesara 30 kg? Respondé en una línea.", "think": True}]},
    {"id": "tk2_img", "system": SYSTEM, "maxOut": 3000, "think": False, **sampler_app, "text": "-",
     "turns": [{"image": "rx.jpg", "text": PROMPTS["rx"], "think": True}]},
    {"id": "tk2_app", "system": SYSTEM, "maxOut": 3000, "think": False, "penalties": "app", **sampler_app,
     "text": "-", "turns": [{"text": "¿Qué significa tener la ferritina baja?", "think": False, "maxOutMsg": 2048},
                            {"image": "rx.jpg", "text": "Radiografía de tórax de un adulto con fiebre y tos de 5 días. "
                             "¿Qué ves?", "think": True, "maxOutMsg": 3584}]},
]
# TB (2026-12-05): en la app, un seguimiento de texto en un chat con imagen razonó en bucle (la lista de valores del
# análisis 16 veces, 7700 chars) hasta agotar maxOutputToken y no respondió nada. ¿Respeta el modelo un tope de
# razonamiento? LiteRT-LM lo implementa como restricción de decodificación (ThinkingBudgetConstraint) y lo ignora,
# con un aviso en el log, si el modelo no define thinking_end_token_ids. Un turno con tope 64 y dos con tope 256
# (el modo lo fija el primer mensaje: ¿el tope también?).
tests += [
    {"id": "tb_b64", "system": SYSTEM, "text": Q_TK, "maxOut": 1500, "think": True, "budget": 64, **sampler_app},
    {"id": "tb_b256_2t", "system": SYSTEM, "maxOut": 1500, "think": True, "budget": 256, "penalties": "app",
     **sampler_app, "text": "-",
     "turns": [{"text": Q_TK, "think": True, "budget": 256}, {"text": Q_TK2, "think": True, "budget": 256}]},
]
# E2: tk2_img (GPU, razonamiento, semilla 7) dijo "normal" ante la neumonía; el 3/3 con razonamiento era de la CPU
# de la notebook. En la GPU la salida es determinística por semilla: hacen falta otras semillas y el control normal.
tests += [
    {"id": f"rx_think_s{sd}", "system": SYSTEM, "text": PROMPTS["rx"], "image": "rx.jpg", "maxOut": 3000,
     "think": True, **sampler_app, "seed": sd} for sd in (11, 23)
]
# SG (2026-12-05): en la app, el seguimiento «¿Qué estudios pedirías primero y por qué?» después de interpretar un
# análisis razonó en bucle y, con el tope de razonamiento, respondió que la glucemia de 131 era normal (al revés
# que su primera respuesta). Ese razonamiento no mira la pregunta: reinterpreta el análisis desde cero. Igual que
# la app (su system prompt, la imagen que preparó, semilla 0 como el default de SamplerConfig, tope 1536) y tres
# variantes: con una línea que orienta el seguimiento, sin NoRepeatNgram y con otra semilla.
SYSTEM_APP = 'Sos un asistente médico para profesionales y estudiantes de ciencias de la salud. Respondé en español, con registro profesional y claro, sin modismos. Cuando hay una imagen, basate en lo que muestra y en la pregunta; si algo no se lee o no se puede afirmar, decilo. Señalá los hallazgos que requieran atención urgente. No reemplazás la evaluación de un profesional. Usá Markdown simple: títulos, negritas, listas y tablas para los valores de laboratorio. No uses LaTeX ni fórmulas con el signo $. Cuando calcules una cantidad (una dosis, un total), escribila sin separador de miles: 3150 mg, no 3,150 ni 3.150. Para los decimales usá coma (1,5 mg).'
Q_HEMO = ("Interpretá este análisis de laboratorio: qué valores están fuera de rango, qué cuadros sugieren en "
          "conjunto y qué estudios o consultas convendría hacer.")
Q_SEG = "¿Qué estudios pedirías primero y por qué?"
Q_SEG_GUIA = ("(Seguimiento: respondé esta pregunta concreta apoyándote en tu respuesta anterior, sin volver a "
              "interpretar todo el análisis.) " + Q_SEG)


def sg(id_, penalties, seed, q2):
    t = {"id": id_, "system": SYSTEM_APP, "maxOut": 3584, "think": True, "budget": 1536,
         "topK": 40, "topP": 0.9, "temperature": 0.45, "seed": seed, "text": "-",
         "turns": [{"image": "hemo_app.jpg", "text": Q_HEMO, "think": True, "budget": 1536, "maxOutMsg": 3584},
                   {"text": q2, "think": True, "budget": 1536, "maxOutMsg": 3584}]}
    if penalties:
        t["penalties"] = "app"
    return t


tests += [sg("sg_app", True, 0, Q_SEG), sg("sg_guia", True, 0, Q_SEG_GUIA),
          sg("sg_sin_ngram", False, 0, Q_SEG), sg("sg_s7", True, 7, Q_SEG)]

json.dump({"tests": tests}, open(os.path.join(OUT, "plan.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
json.dump([{"n": i, "kind": k, "value": v} for i, k, v in vals],
          open(os.path.join(OUT, "digits_expected.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)
shutil.copy(os.path.join(PV, "hemograma_sintetico.jpg"), os.path.join(OUT, "hemograma.jpg"))
shutil.copy(os.path.join(PV, "rx_neumonia_lm_derecho_cc0.jpg"), os.path.join(OUT, "rx.jpg"))
shutil.copy(os.path.join(PV, "rx_normal_cc0.jpg"), os.path.join(OUT, "rx_normal.jpg"))
from PIL import Image  # noqa: E402
Image.open(os.path.join(OUT, "rx.jpg")).convert("RGB").save(os.path.join(OUT, "rx_rgb.jpg"), quality=95)
print(f"plan: {len(tests)} pruebas · relleno {len(relleno)}/{len(relleno_xl)} chars · lista {len(lista)} chars")
print(lista[:200] + " …")
