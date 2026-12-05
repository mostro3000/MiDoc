# MiDoc — feasibility analysis: a medical chat with MedGemma 2, 100% on the Galaxy S25 Ultra

> Translated from the original Spanish. This is the feasibility study written while MiDoc was being built: several
> plans below have since been implemented, and [DEVELOPMENT.md](DEVELOPMENT.md) describes the current design. The
> measurements used Spanish prompts, except some X-ray runs with the model card's English prompt; the app's other
> interface languages have not been evaluated with the model.

Date: 2026-12-04; updated 2026-12-05. Status: **phase 0 done**: MedGemma 2 E4B ran on the S25 with text and
images (sections 2 and 3); **the app (phase 1) is under way**. Sources: the MedGemma 2 model card (Hugging
Face / Google); the LiteRT-LM guide; GitHub issues; the `litertlm-android` 0.20.0 and 0.20.1 API inspected with
`javap`; the author's earlier, unpublished prototype — an on-device Gemma 4 E4B chat with RAG; tests on the
phone with litertlm 0.20.1; and tests on a laptop (section 3). Design requirement: **everything runs on the S25
Ultra**, with no server.

## Conclusion

**It can be done, and it has been measured on a Galaxy S25 Ultra.** MedGemma 2 E4B runs on the phone with text
and images, on the GPU, with `litertlm-android` 0.20.1, the same library the earlier prototype uses (sections 2
and 3). Google publishes it already converted for that runtime (`medgemma-2-e4b-it.litertlm`, 4.69 GB, with
vision and audio included): nothing had to be converted.

- It loads in 8–13 s, generates at 11–14 tok/s and processes an image at 1120 tokens in 8–13 s (at 280 tokens,
  in ~1 s). It uses ~1 GB of process memory plus ~4.5 GB of graphics memory.
- **It copies numbers without errors**: 30/30 with 900, 2500 and 5400 tokens of context, on GPU and on CPU. The
  GPU bug that corrupts digits (#4001) does affect, on the same phone, the Gemma 4 E4B used by the earlier
  prototype, but not this file.
- It read the photo of the blood test without inventing values, and better than Gemma 4.
- The CPU is not usable for images (Samsung kills the app when it goes over 6 GB of memory) and this chip has no
  NPU for the model: the app uses the GPU for everything.
- About 70% of the earlier prototype's code is reused (the engine with its workarounds, history, export, UI).
  All of the RAG (~2.5 GB of data on the phone) and Gemini Nano are removed. Left out: the 26B (18–19 GB
  quantized; the phone has 12 GB) and Ollama (it is a server).

**The remaining risk is clinical: false negatives with images** (section 3, "The X-ray"). With a pneumonia
X-ray, the model answered "normal" in all 15 runs without reasoning, on the phone and on the laptop, regardless
of prompt, seed, budget or precision. With reasoning enabled, the laptop CPU flagged the right-lung opacity with
all 3 seeds tried, **but the phone GPU, with the same 3 seeds, answered "normal" all 3 times** (bench E2,
2026-12-05); the normal control film came out normal on both. In other words: **today, on the phone, the app
does not detect that pneumonia, not even with reasoning.** The app still reasons with images (it makes nothing
worse and costs ~1 more minute) and warns in every answer that **a "normal" from the model rules nothing out**.
These are two images: before promising anything with X-rays, the model has to be measured on a set of X-rays
with known diagnoses (section 9).

## 1. The model

|                 | MedGemma 2 E4B                               | MedGemma 2 26B (A4B)              |
|-----------------|----------------------------------------------|-----------------------------------|
| Parameters      | ~8B total (4.5B effective)                   | 25.2B (3.8B active, MoE)          |
| Input           | text, images, audio                          | text, images                      |
| On the S25?     | **Yes**: `.litertlm` 4.69 GB, ~4–5 GB of active RAM | No: 18–19 GB quantized     |

- By Google, based on Gemma 4, released 2026-12-03 (version 2.0.0). It uses Gemma 4's native vision encoder
  (MedGemma 1/1.5 used one derived from MedSigLIP). Trained on chest X-ray, dermatology, histopathology, fundus,
  ECG, mammography and ultrasound.
- LiteRT bundle: mixed int4/int8 PTQ; vision signatures of **280, 560 and 1120 tokens per image** (the model
  card evaluated 2D images at 1120); audio 16 kHz mono, up to 30 s; recommended context 8192 (configurable up to
  32,768 in LiteRT-LM).
- Access: *gated* repo. The HAI-DEF terms have to be accepted on Hugging Face (immediate approval), and the
  download needs a token.

### Is it worth it compared with the Gemma 4 E4B already on the phone?

Model card benchmarks (BF16 weights, image at 1120 tokens):

| Test                                 | MedGemma 2 E4B | Gemma 4 E4B | MedGemma 1.5 4B |
|--------------------------------------|---------------:|------------:|----------------:|
| MIMIC-CXR (F1, 5 findings)           | 86.3           | 74.2        | 89.5            |
| CheXpert (F1)                        | 48.8           | 34.9        | 48.2            |
| Chest ImaGenome (IoU, localization)  | 53.7           | 21.5        | 38.0            |
| PathMCQA (histopathology)            | 63.3           | 42.7        | 70.0            |
| US-DermMCQA (dermatology)            | 68.5           | 62.0        | 73.5            |
| MedQA (text)                         | 82.3           | 74.0        | 69.1            |

A clear improvement over Gemma 4 across the board. MedGemma 1.5 4B (Gemma 3) wins in some image
classifications, but its `.litertlm` is a community conversion with a 2048-token window: not advisable as the
main model.

With photos of documents, such as a lab report, the model card promises no advantage: in extraction from PDF lab
reports it scores 94.0 versus 93.4 for Gemma 4. On the phone, with the same prompt and 280 tokens per image,
MedGemma 2 read the blood test better than Gemma 4 (one run each; section 3). The published advantage is in
medical images proper; on the only X-ray tested, the `.litertlm` did not show it (section 3).

Caveats from the model card itself:
- It is not clinical-grade ("starting point for developers").
- The evaluations were done mainly with English prompts: **Spanish has not been evaluated**, although the
  Gemma 4 base is multilingual.
- The quantized versions (such as the `.litertlm`) were not evaluated and must be validated separately.
- There are no published benchmarks for ECG, mammography or ultrasound.

## 2. Performance on the S25 Ultra (measured)

Measured on 2026-12-05 with MedGemma 2 E4B and `litertlm-android` 0.20.1 (details in section 3). Battery saver
was on (`low_power=1`), so the speeds are a floor; the battery went from 31 to 41 °C.

| Text / vision | Load | Prefill | Generation | Image at 1120 tokens | Memory |
|---------------|------|--------:|-----------:|----------------------|--------|
| **GPU / GPU**, default activations (FP16) | 13 s the 1st time, 8 s afterwards | 640–930 tok/s | 11–14 tok/s | 8–13 s; 1st token at 10–15 s | ~1 GB of process memory + 4.2–4.6 GB of graphics memory |
| GPU / GPU, FP32 | 11 s | 550–590 tok/s | 11–14 tok/s | 47–49 s | 1 GB + 5.4–5.6 GB |
| CPU / GPU | 17 s | 107–113 tok/s | 8.5–8.8 tok/s | 8–20 s; 1st token at 21–31 s | 4.8 GB + 0.6 GB |
| CPU / CPU | 14 s | 75–108 tok/s | 9.2–10.5 tok/s | does not finish (goes over 6 GB) | 4.1–4.7 GB with text only |

- **With 280 tokens per image** (GPU / GPU) the image is encoded in 0.7–1.1 s and the first token arrives at
  ~2 s.
- Compared with the model card (S26 Ultra on GPU: 1138 tok/s prefill, 17.2 tok/s generation and 0.68 s per image
  at 280), the S25 achieves ~60–80% in prefill and ~75% in generation, and encodes the image at 280 in a similar
  time. The earlier estimate (~13 tok/s) held.
- The image at 1120 takes 10–20 times longer than at 280: 8 s with the phone cool, 13 s when hot.
- A turn with an image at 1120: ~45 s with a 300-token answer and ~105 s with a 1000-token one (the blood test).
  With 280: ~25 and ~75 s.
- Memory: on GPU the process uses ~1 GB and the rest is graphics memory (total PSS ~5.2 GB). Samsung kills any
  app that goes over 6 GB of anonymous memory (Heimdall, section 4); on GPU the app stays far below that.
- FP32 is not needed (with FP16 the numbers come out exact) and it quadruples the image time.
- The CPU is only useful as a fallback for text: it generates at 9–10 tok/s, but prefill is ~8 times slower
  (63 s to the first token with 5000 tokens of context) and it builds a 2.75 GB XNNPACK cache on disk.

## 3. What was verified

**`litertlm-android` 0.20.0 API** (javap on the AAR in the Gradle cache):
- `EngineConfig(modelPath, backend, visionBackend, audioBackend, maxNumTokens, maxNumImages, cacheDir,
  activationDataType, speculativeDecodingConfig)`.
- `Content.ImageBytes/ImageFile/AudioBytes/AudioFile`; `Contents.of(...)`;
  `Conversation.sendMessageAsync(Contents, MessageCallback, …)`.
- `ConversationConfig(systemInstruction, initialMessages, tools, samplerConfig, …, thinkingConfig, …)`;
  `Message.user(Contents)`, `Message.model(String)`.
- `ModelInfo.from(path).inputModalities()` (whether the file includes vision or audio);
  `ExperimentalFlags.visualTokenBudget`.

**The earlier prototype's `gemma-4-E4B-it.litertlm`** (3.66 GB) includes a vision encoder, an audio encoder and
an MTP drafter, but its vision signatures only go up to **280 tokens per image**. Asking for 560 gives
`INVALID_ARGUMENT: … maximum available signature length (280)`. MedGemma 2's goes up to 1120.

**Vision test with Gemma 4 E4B on a laptop.** A laptop CPU (10 threads), 280 tokens per image, the GemmaEngine
sampler (temperature 0.45, top-k 40, top-p 0.9), no reasoning. It uses the same neutral system prompt that will
be used with MedGemma 2. Scripts and images are in `scripts/prueba_vision/`; the raw outputs are not published.

Three seeds per case (7, 11 and 23):

| Case | Got right | Got wrong | Times |
|------|-----------|-----------|-------|
| Photo of a synthetic blood test (Hb 10.2; MCV 72; ferritin 8; glucose 131; HbA1c 7.1; LDL 162) | The numbers and ranges it cited were correct in 3/3; anemia, hyperglycemia and high LDL in 3/3 | It omitted MCV and ferritin in 3/3 (it reported 5 of the 7 abnormal values) and then recommended ordering them; iron deficiency 0/3; "diabetes or prediabetes" («diabetes o prediabetes») in 3/3, when the criteria for diabetes are met; one invented term ("Retículo endomócrito") | 1st token 17–27 s, ~4.6–4.9 tok/s |
| Real chest X-ray (CC0; according to the source, right middle lobe pneumonia; arrow erased) | Right basal opacity or consolidation, with pneumonia among the options, in 3/3 | It placed it in the lower lobe (3/3); it added a pleural effusion that the source does not mention (2/3); out-of-place differentials, such as "tension pneumothorax" («neumotórax a tensión») | 1st token 14–21 s, ~4.7 tok/s |

An earlier run with a different system prompt did read the ferritin and concluded iron-deficiency anemia: the
prompt matters. What repeats: generic Gemma 4 reads the numbers it cites correctly, but omits data, reasons
weakly on medical matters and adds undocumented findings. The times are from the laptop CPU and do not predict
the phone's.

**Comparison with MedGemma 2 (partial).** Ollama's `medgemma2:e4b` (GGUF Q4_K_M) was used with the same prompt,
the same sampler and three seeds. Ollama assigned ~439 tokens to the blood-test image; that value cannot be
configured. This run used the laptop's integrated GPU via Vulkan, not the CPU.

- **Blood test:** anemia, hyperglycemia and high LDL in 3/3. With 2 of 3 seeds **it mixed up reference ranges
  between rows**: for glucose it took ferritin's "30–400" and declared it "within range" («dentro del rango»), and it gave ferritin
  the platelet range. It omitted MCV or ferritin in 2/3. Iron deficiency 1/3; diabetes stated in 2/3. Generation
  3.1–3.4 tok/s.
- **X-ray:** on the integrated GPU it failed with `vk::DeviceLostError` and the runner crashed; the first attempt
  on CPU was cut short for lack of memory. With ~10 GB free, it worked on CPU: see "The X-ray", below.

Interpretation: in this test MedGemma 2 **did not read the lab-report photo better** than Gemma 4; it did worse
at reading the table. The test cannot separate the model from the environment: GGUF Q4_K_M, Vulkan on an
integrated GPU and 439 tokens per image. The model card does not promise an advantage with documents either: in
extraction from PDF lab reports it gives 94.0 for MedGemma 2 and 93.4 for Gemma 4. The published advantage is in
medical images (X-ray, histopathology, skin). The comparison that matters was done later on the phone, with the
official `.litertlm` (below).

With a "Rioplatense" (River Plate Spanish) system prompt, the model opened with "Che, te tiro la mano" (slang,
roughly "Hey, let me give you a hand"). It is better to ask for a neutral professional register.

**On the phone (phase 0, 2026-12-04).** Bench app `ar.com.mt0.midoc` (`BenchActivity`, litertlm 0.20.1) and
scripts in `scripts/banco/` (see `scripts/banco/README.md`). First, **Gemma 4 E4B on GPU** ran as a reference,
with the default activations (what the earlier prototype uses) and 280 tokens per image. The raw outputs are not
published.

Conditions: S25 Ultra with battery saver on (`low_power=1`), so the speeds are a floor. Battery at 33–37 °C.
Number copying with greedy decoding, no penalties; images with the earlier prototype's sampler.

| Test | Context | Result | Prefill | Generation |
|------|--------:|--------|--------:|-----------:|
| Copy 30 numbers (national ID numbers (DNI), record numbers, decimals) | 912 | **30/30 exact** | 470 tok/s | 15.4 tok/s |
| The same, after a clinical history | 2491 | **8/30**: `5460060→5460006`, `16.887.842→16.887.8842` (an ID number written with Spanish thousands-separator dots), lost spaces, numbering restarted | 523 tok/s | 18.8 tok/s |
| The same, with more clinical history | 5414 | **0/30**: garbage | 822 tok/s | 16.6 tok/s |
| Blood-test photo | 1270 | anemia; high glucose, HbA1c and LDL; it omits MCV, does not read the white-cell or ferritin ranges, says that creatinine (1.0; range 0.7–1.3) is "at the upper limit" («en el límite superior»); "possibly iron-deficiency" («posiblemente ferropénica») | 376 tok/s | 16.0 tok/s |
| X-ray | 841 | right-sided consolidation, pneumonia; it places it in the lower lobe and adds an effusion | 493 tok/s | 15.9 tok/s |

- The corruption is deterministic: the earlier short run gave exactly the same errors with 2491 tokens.
- Load: 12.6 s cold (it compiles kernels; ~34 MB cache) and 7.6 s afterwards.
- Memory: ~1.1 GB of process RAM plus ~5.1 GB of graphics memory.
- At the end, the battery was at 37 °C and the thermal status at 2 (moderate).
- With Gemma 4, CPU, text on CPU with vision on GPU, explicit FLOAT16 and FLOAT32 were not run: they were
  measured directly with MedGemma 2.

**MedGemma 2 E4B on the phone (2026-12-05).** Same bench and same conditions, with
`medgemma-2-e4b-it.litertlm` (4.69 GB, SHA-256 verified) and 1120 tokens per image except where noted. The raw
outputs (the configuration matrix and the X-ray diagnostics) are not published. Speeds and memory are in
section 2.

Copying 30 numbers, greedy:

| Text | Activations | 912 tokens | 2555 tokens | 5397 tokens |
|------|-------------|-----------:|------------:|------------:|
| GPU | default | 30/30 | 30/30 | 30/30 |
| GPU | FLOAT16 | 30/30 | 30/30 | 30/30 |
| GPU | FLOAT32 | 30/30 | 30/30 | 30/30 |
| CPU | default | 30/30 | 30/30 | 30/30 |

- #4001 does not show up with this file, even though Gemma 4 E4B, with the same runtime and on the same phone,
  gave 0/30. The risk depends on the `.litertlm`: the test has to be repeated with every new model or version.
- "Default" and FLOAT16 give the same memory and speed: the GPU uses FP16 by default.
- FLOAT32 worked on this S25 with 0.20.1 (#4825 was with E2B and 0.20.0).

Blood test, one run per configuration (seed 7, the app's prompt and sampler):

| Model and configuration | Result |
|-------------------------|--------|
| MedGemma 2, GPU, 1120 | All 10 values and their ranges, correct; the 7 abnormal ones; "microcytic, iron-deficiency anemia" («anemia microcítica y ferropénica»); it does not name diabetes |
| MedGemma 2, GPU, 280 | All 10 values and their ranges, correct, in a table; the 7 abnormal ones; iron-deficiency anemia; "diabetes mellitus or prediabetes" («diabetes mellitus o prediabetes»); it calls everything abnormal "urgent" («urgente»), LDL included |
| MedGemma 2, text on CPU and vision on GPU, 1120 | It leaves ferritin out of the abnormal values, although it says it is very low; "diabetes or prediabetes" («diabetes o prediabetes») |
| MedGemma 2, GPU FP32, 1120 | It omits ferritin and recommends ordering it; "microcytic and normocytic" («microcítica y normocítica»; it contradicts itself); values in LaTeX (`$10,2 \text{ g/dL}$`, with a Spanish decimal comma) |
| Gemma 4 E4B, GPU, 280 | See the previous table: it omits MCV and misreads two ranges and the creatinine |

No run invented numbers. With the same budget (280) and the same prompt, MedGemma 2 read better than Gemma 4.
Across the MedGemma 2 runs, what changes is what it highlights, not the values: ferritin is missing in one and
left out of the list of abnormal values in another.

**The X-ray (2026-12-05).** Image: `rx_neumonia_lm_derecho_cc0.jpg`, right middle lobe pneumonia (CC0).
Control: `rx_normal_cc0.jpg`, a normal film (CC0). Each answer was scored with `rx_verdict` from
`scripts/banco/puntuar.py` (a finding counts if it has no negation before it in the same sentence) and was also
read in full. The raw outputs are not published.

| Model and mode | Runs | Pneumonia flagged | False positive on the normal film |
|---|---|---|---|
| `.litertlm`, no reasoning | 12 on the phone GPU and 3 on the laptop CPU: our prompt or the model card's, English or Spanish, seeds 7/11/23, 280/560/1120 tokens, FP16 or FP32, grayscale or RGB | **0/15** | 0/1 |
| `.litertlm`, with reasoning | laptop CPU, 1120 tokens, our prompt, seeds 7/11/23 | **3/3** | 0/2 |
| `.litertlm`, with reasoning | **phone GPU** (text and vision), 1120 tokens, our prompt, seeds 7/11/23 (benches TK2 and E2) | **0/3** | 0/1 |
| `.litertlm`, targeted question ("Is there any lung opacity or consolidation? If there is, state which lung and which zone." — «¿Hay alguna opacidad o consolidación pulmonar? Si la hay, indicá en qué pulmón y en qué zona.») | laptop, seed 7 | 1/1 | 0/1 |
| Ollama GGUF Q4_K_M, CPU | our prompt, seeds 7/11/23 | 2/3 | 0/3 |
| Ollama GGUF | model card prompt | 0/3 | — |
| Ollama GGUF | targeted question | 1/1 | 0/1 |
| Gemma 4 E4B | our prompt | 4/4 | no control |

Interpretation:
- **The model sees the lesion — on the laptop CPU.** With reasoning or with a specific question it describes it
  in the right place ("focal opacity in the right lower lung field", «opacidad focal en el campo pulmonar
  inferior derecho») and proposes pneumonia, atelectasis or a mass. On the normal film it does not invent it. In
  "describe the image" mode, without reasoning, it writes a boilerplate normal report.
- **Without reasoning**, the result does not depend on the phone or on the GPU: the laptop CPU with the same file
  gives the same verdict. Nor does it depend on the budget, the color, the seed, the language or the sampler.
- **With reasoning, it does depend:** the phone GPU answers "normal" (pneumonia flagged 0/3) where the laptop CPU
  flags it 3/3, with the same seeds, prompt and budget. On the GPU the reasoning also says "Lung fields appear
  clear": it is not that the model sees the lesion and leaves it out of the answer. The output on the GPU is
  deterministic per seed (six identical runs, character for character, in bench TK).
- The reasoning arrives on the message's `thought` channel (`Message.channels`), in English: 2000–3000
  characters in the five runs. It costs time: on the laptop, the answer with an image took 51–67 s without
  reasoning and 132–184 s with reasoning. On the phone GPU, the X-ray with reasoning took 68–101 s (15 s to the
  first token, which is the image), versus ~40 s without reasoning; a short text question goes from 13 to 27 s.
  The reasoning does not stay in the context: `getTokenCount()` does not count it.
- These are two images: enough to choose the design, not to measure sensitivity or specificity.

Memory and CPU:
- Text and image on CPU: in the matrix, Samsung killed the app while it was encoding the first image (Heimdall:
  "Trigger Global kill … Threshold=6291456KB", with 6.8 GB of anonymous memory). Repeated with the XNNPACK cache
  already built, it was not killed: it went to swap (6.5 GB, 5 million major page faults) and after 8 minutes,
  with no answer, it was stopped by hand.
- The CPU builds a 2.75 GB XNNPACK cache on disk per cache folder.
- There is no NPU: the log says "NPU accelerator could not be loaded and registered" (section 8).
- Heat: each configuration started with the battery at 31–38 °C (the script waits for it to cool down) and ended
  at 37–41 °C, with thermal status 2–3.

## 4. Technical risks and how to tackle them

1. **Corrupted digits on GPU.** Measured on the S25 (section 3): it depends on the model file.
   - Gemma 4 E4B on GPU, with the default activations, copied 30/30 numbers with 912 tokens of context, 8/30
     with 2491 and 0/30 with 5414. This is #4001 (FP16 past ~2048 tokens); #4749 reports the same.
   - MedGemma 2 E4B copied 30/30 with 912, 2555 and 5397 tokens on GPU (default, FP16 and FP32) and on CPU. FP32
     worked on this S25 with 0.20.1 (#4825 was with E2B and 0.20.0).
   - Plan: GPU with the default activations. The digits test (`scripts/banco`) is repeated with every new model
     or runtime version, and it can stay in the app as a self-test.
2. **False negatives with images (clinical risk).** On the test X-ray, a right middle lobe pneumonia, the
   official `.litertlm` answered "normal" in all 15 runs without reasoning, regardless of configuration, prompt,
   seed and budget. On the laptop CPU, with reasoning (3 of 3 seeds) or with a targeted question, it described
   the opacity; **on the phone GPU, with reasoning, it still said "normal" (it flagged the pneumonia in 0 of
   3)**. On a normal control film it did not invent findings (section 3, "The X-ray"). Two images do not measure
   sensitivity, but they are enough not to treat a "normal" from the model as reassuring. Done: reasoning in
   every chat with images and an explicit warning in those answers. Vision on CPU does not fit in memory, not
   even with the text on GPU (bench H). To do: test the targeted question on the GPU, and measure sensitivity and
   specificity with X-rays of known diagnosis before offering the feature as anything more than an aid
   (section 9).
3. **Image format.** Confirmed: the AAR's runtime decodes with stb_image (`stb_image_preprocessor.cc` in the
   log), which does not read HEIC or WebP and does not apply EXIF rotation. It also rescales the image to fill
   the budget: at 1120 tokens, the 900×1100 blood test became 1440×1728 (9720 patches of 16×16, maximum
   10,080). Plan: decode in Kotlin (`ImageDecoder` honors EXIF), rescale (1120 tokens ≈ 2.6 MP; 280 ≈ 0.65 MP)
   and re-encode as JPEG.
4. **Memory: Samsung's Heimdall.** It kills any app with more than 6 GB of anonymous memory, even in the
   foreground. On GPU the process uses ~1 GB and the rest is graphics memory, which does not count. On CPU it
   uses 4.1–4.7 GB with text only, and with vision on CPU it never gets to answer: it is killed at 6.8 GB or it
   goes to swap (section 3). Plan: text and vision on GPU; the CPU only as a fallback for text, without images.
5. **Context filling up.** The window is 8192 tokens; each image at 1120 takes 1120, and reasoning uses more.
   Plan: trim the history when nearing the limit (recreate the conversation with the last turns) and choose the
   budget per image.
6. **Re-encoding images.** The runtime does not cache image embeddings (#4211): if each question creates a new
   conversation, as the earlier prototype does, every follow-up question reprocesses the image. Plan: one live
   `Conversation` per chat, so that the image stays in the KV cache.
7. **Known litertlm hangs**, already solved in the earlier prototype and inherited:
   - `sendMessageAsync` that never returns: watchdog and a dedicated thread.
   - `close()` called from the callback: close on another thread.
   - SIGSEGV with long prompts: context cap and recovery.
   - There is no real cancellation, so there is no stop button. (Since then the app has a *Stop* button, which
     uses `Conversation.cancelProcess()` from 0.20.1.)

   With a persistent conversation, the long-prefill SIGSEGV has to be re-validated.
8. **Version.** The bundle requires 0.20.1 or later: the bench uses 0.20.1 and it works. Google's Gallery 1.0.23
   cannot import it (gallery #1622). Still to check whether the forced R8 8.13.25 is still needed.
9. **Heat.** 10–20 minutes of continuous use take the battery to ~40 °C (thermal status 2–3), and the image at
   1120 goes from 8 to 13 s. The figures in section 2 are with the battery at 31–41 °C.
10. **Answer format.** It answers in Markdown, with tables and bold text, and once it put the values in LaTeX
   (`$10,2 \text{ g/dL}$`). Plan: render tables in the bubble and ask in the system prompt not to use LaTeX.
11. **Memory and background.** The 12 GB are tight according to the guide; in the background lmkd kills the
   app, as happens with the earlier prototype. Plan: a foreground service during generation. Also, with the
   screen off or behind the lock screen, Android freezes the process and the answer stalls until the user comes
   back (2026-12-05: the watchdog cut it off on unlock). The app keeps the screen on while it answers, and the
   watchdog discounts the frozen time.
12. **Privacy beyond INTERNET.** Without network permission the app sends nothing, but Android's **Auto Backup**
   can upload `files/` (chats and images) to Google Drive. Plan: `allowBackup="false"` and data extraction
   rules; optionally, a biometric lock on opening.

## 5. What is reused from the earlier prototype

| Earlier prototype | In MiDoc |
|-------------------|----------|
| `llm/GemmaEngine.kt` (watchdog, threads, turn semaphore, GPU→CPU) | Adapted: `visionBackend`, `audioBackend`, `maxNumImages`, `Contents` with images, persistent conversation, reasoning, optional FP32 |
| `llm/ChatEngine.kt` | The signature changes: `ask(system, partes)` with text and images; `ragContextChars` goes |
| `llm/NanoEngine.kt` + ML Kit | Removed, and with it the telemetry that had to be blocked |
| `rag/*` (index, FTS5, embedder) | Removed; `sqlite-bundled` is no longer needed (it was only there for FTS5) |
| `ChatViewModel.kt` | Adapted: no RAG, attachments, multi-turn; crash recovery and the model selector are kept |
| `ChatHistoryStore.kt` | New column with the image paths (JSON) |
| `ChatExporter.kt` | Images in the PDF |
| `ui/ChatScreen.kt` | Adapted: attaching (gallery and camera), thumbnails, images in bubbles, collapsible reasoning; the RAG source citations go |
| `scripts/push_all.sh` | Adapted (a single 4.69 GB file) |
| Build (AGP 8.6.1, R8 8.13.25, Kotlin 2.3.21, system Gradle 8.7) | Same |

## 6. Proposed design

- Package `ar.com.mt0.midoc`, minSdk 31, arm64 only, **no INTERNET and no backup**.
- Models in `files/models/`, as in the earlier prototype: `medgemma-2-e4b-it.litertlm` and, optionally,
  `gemma-4-E4B-it.litertlm` for comparison. App sandboxes are not shared: the model has to be pushed again
  (`adb push` + `run-as`) or imported from the Downloads folder.
- Engine: `EngineConfig(backend = GPU, visionBackend = GPU, audioBackend = CPU, maxNumTokens = 8192,
  maxNumImages = 4)`, with the default activations: FP16, exact with MedGemma 2. FP32 adds nothing and
  quadruples the image time. If the GPU fails, text on CPU **without images**: with vision on CPU the app never
  gets to answer (Heimdall). Audio remains unmeasured.
- `ConversationConfig(systemInstruction, initialMessages, samplerConfig, thinkingConfig)`; `initialMessages` is
  used when reopening a chat from the history.
- The image goes before the text in each message, as the model card asks. Reasoning from previous turns is not
  re-injected.
- **Reasoning in every chat with images.** `sendMessageAsync` accepts its own `ThinkingConfig`, but in 0.20.1
  **the mode is set by the first message of the conversation** and afterwards it is ignored in both directions
  (benches TK and TK2): off → on does not reason, and on → off → on reasons in all three. The first version of
  the app requested it per message, and an X-ray sent after a text question came out without reasoning. Now the
  mode is part of the conversation (`convThink`). If it changes, the conversation is rebuilt from the text
  history, unless it already has images: then it keeps reasoning, because rebuilding it would leave it without
  them. In a chat with images the "Reasoning" chip ("Razonar" in the Spanish UI) stays on and locked. The
  reasoning arrives through `Message.channels["thought"]`, in English: it is shown live and collapsed (labeled
  "Reasoning"; "Razonamiento" in the Spanish UI), and it is not saved as the answer. It takes up no context (`getTokenCount()` does
  not count it).
- **Follow-ups in a chat with an image: open problem.** In the app, the first answer about a lab report was
  fine: glucose 131, HbA1c 7.1% and LDL 162 as high, "suggest diabetes" («sugieren diabetes»). But the follow-up
  "Which tests would you order first, and why?" («¿Qué estudios pedirías primero y por qué?») reasoned without
  looking at the question: it re-interpreted the lab report from scratch, marked those three values as "Normal"
  in its first reading, and then repeated the list 16 times, with mutations (hemoglobin went from 10.2 to 10.0),
  until it used up the 3584 output tokens, without answering (7 min). With the app's fixed seed (0, the
  `SamplerConfig` default) it repeats the same way. What the app does now:
  - a reasoning cap of 1536 tokens (`ThinkingConfig(true, 1536)`; bench TB: the model respects it, in every
    turn). It is a backstop: with the cap the model answered, but it inherited the error ("the blood glucose of
    131 is normal", «la glucemia de 131 es normal», the opposite of its first answer) and the answer also went
    into a loop;
  - a cut-off for repeated lines (the same line five times), in the reasoning and in the answer, in addition to
    the one for consecutive repetition: that loop is cut at ~2000 chars of reasoning, with no answer and with a
    warning. Over 91 saved normal answers and reasoning traces, it gave no false positives;
  - a failed answer (loop, empty, watchdog) does not go back to the model: the conversation is discarded and,
    when it is rebuilt, that question and that answer are left out.

  On retrying the same question, with the conversation rebuilt without the broken turn (text only: the image was
  no longer there), the follow-up came out fine. The reasoning read the question («the user is asking for the
  *next* steps»), gave HbA1c and LDL as high and prioritized sensibly: iron deficiency, glucose and lipids.

  Bench SG1 (2026-12-05): the same case as in the app, with its system prompt, the image it had prepared, seed 0
  and cap 1536.
  - `sg_app` reproduced the app letter for letter: the same «131: normal» and the same loop. Without the app's
    detector, the answer kept looping up to the cap and the numbers mutated (131 → 13, 130, 113). That is what to
    expect if NoRepeatNgram forces a different token in each copy: cutting a loop quickly also protects the
    values.
  - `sg_guia` prefixed the question with «(Seguimiento: respondé esta pregunta concreta apoyándote en tu
    respuesta anterior, sin volver a interpretar todo el análisis.)» ("(Follow-up: answer this specific question
    building on your previous answer, without interpreting the whole study again.)"). The reasoning took it into
    account, gave the three values as high, and the answer came out fine, with no loop.

  The app now prefixes that line to every text question in a chat with images; the bubble and the history keep
  the question as typed. On the phone, with the app, the follow-up came out identical to `sg_guia` (1637 chars
  of answer, 4582 of reasoning, 249 s). It is one case and one seed. Still to measure:
  - without NoRepeatNgram and with another seed (SG2, cut short by the battery);
  - other follow-ups;
  - that the line does not get in the way of questions about the image itself («¿y la base derecha?», "and the
    right base?").
- Attaching:
  - the system photo picker, with no permissions;
  - the camera through the `TakePicture` intent, without the CAMERA permission;
  - "Share with MiDoc" from other apps (WhatsApp, gallery, files);
  - optional cropping before sending, to gain detail in the area of interest with the same budget.
- Budget per image: `ExperimentalFlags.visualTokenBudget` works in 0.20.1, set before creating the engine.
  "Detail" ("Detalle") at 1120 tokens (what the model card evaluated; first token at 10–15 s) or "Fast"
  ("Rápido") at 280 (~2 s). On the two images tested, 280 was not worse; the default will be chosen with the
  X-ray set (section 9). Still to check whether it can be changed without reloading the engine.
- Sampler: the earlier prototype's (temperature 0.45, top-k 40, top-p 0.9). The model card's (1.0; 64; 0.95)
  changed nothing on the X-ray, and the lower one is the one that suits copying numbers.
- System prompt in Spanish, in a neutral professional register (the one in `scripts/prueba_vision/prompts.py`
  worked), without LaTeX.
- Answers in Markdown with tables: the blood test came back as a table. The earlier prototype's lightweight
  Markdown (`buildMarkdown` in `ChatScreen.kt`: bold, italics, code, bullets, headings) does not render tables;
  they have to be added.
- Medical disclaimer on first use and a permanent notice: it does not replace a medical consultation and it can
  be wrong. In answers with an image, additionally: **a "normal" from the model rules nothing out**.

## 7. License (HAI-DEF) and medical use

- Personal and research use: nothing was found in the terms that prohibits it; accepting the *gate* means
  agreeing to be bound by them.
- If it is distributed (to others), one has to:
  - include a NOTICE file with the HAI-DEF text and a copy of the terms;
  - pass the restrictions of section 3.2 on to users;
  - mark the modified files;
  - seek health regulatory authorization where applicable.

  The terms apply even if the model is downloaded from Ollama or another source. MiDoc does not distribute the
  model: neither the repository nor the APK includes it, and each user downloads it after accepting the terms.
- The use policy prohibits unlicensed medical practice, automated health decisions, and claiming expertise one
  does not have.
- According to the model card, the outputs are not intended to directly inform diagnosis, patient management or
  treatment, and they require independent verification. The app must be presented as a reference and study
  tool, not a diagnostic one.
- Distributing it as a clinical tool in Argentina would require reviewing ANMAT's regulations on software as a
  medical device. This was not investigated.

## 8. Alternatives evaluated

| Option | Verdict |
|--------|---------|
| Official MedGemma 2 E4B `.litertlm` + LiteRT-LM | **Recommended** |
| Ollama on a PC or server | Discarded: everything has to run on the phone. Also, the Ollama 0.40.16 on the test laptop predates the release that announced MedGemma 2 (0.40.20), and it has no authentication |
| MedGemma 2 26B | Does not fit in 12 GB |
| llama.cpp on Android with GGUF (ggml-org: Q4_K_M 5.65 GB + an mmproj of 560 MB to 1 GB) | Plan B. It supports Gemma 4 vision and audio, but the JNI has to be built with the NDK, and the Adreno GPU (OpenCL) has crash reports with Gemma 4. One report on an 8 Elite gives ~7–8 tok/s, without stating the backend |
| Community MedGemma 1.5 4B `.litertlm` | Better in some image classifications, but it is a community conversion, with a 2048 window and a Gemma 3 base. Possible second model for comparison |
| Google AI Edge Gallery | Useful for trying Gemma 4; today it does not import MedGemma 2 (#1622) |
| S25 NPU (Hexagon, SM8750) | **Not available.** litertlm 0.20.1 has `Backend.NPU`, but it needs a `.litertlm` compiled for that chip and Qualcomm's QNN libraries, which are not in the AAR. MedGemma 2 was only published compiled for the Google Tensor G6 TPU (Pixel 11). In `litert-community`, for SM8750 there are only small models (Gemma 3 1B and 270M, FastVLM 0.5B, EmbeddingGemma); there is no NPU version of Gemma 4 E4B at all. Compiling it oneself (litert-torch, NPU quantization, AOT compilation with Qualcomm's SDK) would be a separate project with an uncertain outcome, and the digits test would have to be repeated. The expected speed gain is small: on the Pixel 11 Pro the TPU generates 18.2 tok/s versus 17.2 for the S26 Ultra GPU. It would help with heat, battery and CPU RAM (183 MB versus 948) |

## 9. Plan

**Phase 0: validate on the S25. Done on 2026-12-05**, except item 4.
1. Bench on the phone (`scripts/banco/`, see `scripts/banco/README.md`): load, first token, tok/s, memory,
   number copying with 900, 2500 and 5400 tokens of context, and the two images, in five configurations
   (section 3). It ran with Gemma 4 E4B, as a reference, and with MedGemma 2 E4B.
2. MedGemma 2: HAI-DEF terms accepted; `medgemma-2-e4b-it.litertlm` downloaded and verified with
   `scripts/banco/bajar_medgemma2.sh`; full matrix at 1120 tokens; the X-ray, repeated with other prompts, seeds,
   color and 280 tokens.
3. On the laptop, the same `.litertlm` on CPU gave the same verdict as the phone without reasoning (with
   reasoning it did not: 3/3 against 0/3, see section 3): it is useful for testing quality without heating up the
   phone. The reasoning, the targeted question and the normal control film were tested
   there (section 3, "The X-ray"). Ollama (GGUF), as a comparison.

   ```bash
   uv venv --python 3.12 /tmp/venv-midoc
   VIRTUAL_ENV=/tmp/venv-midoc uv pip install litert-lm==0.20.1 pillow
   cd scripts/prueba_vision
   /tmp/venv-midoc/bin/python -I vision_test.py ../../dist/medgemma-2-e4b-it.litertlm rx_neumonia_lm_derecho_cc0.jpg --case rx --budget 1120
   ```

   `--card` uses the model card's prompt and sampler; `--think`, reasoning. Run 2–3 seeds per case: a single run
   is not enough to compare.
4. **Pending: X-rays with known diagnosis.** A single image measures nothing. Build an openly licensed set
   (30–50 films, half normal and half with findings) and measure sensitivity and specificity on the laptop:
   `.litertlm` at 280 and 1120 tokens, the Ollama GGUF and Gemma 4. What is promised with images, and with which
   model, depends on that.

**Phase 1: MVP (under way since 2026-12-05).**
- Copy the earlier prototype into MiDoc; remove the RAG and Gemini Nano; upgrade litertlm to 0.20.1.
- Multimodal engine on GPU with a persistent conversation.
- Attaching photos (gallery, camera, share) with preprocessing.
- History with images, and a medical disclaimer.
- No INTERNET and no backup.

**Phase 2: extras.**
- Selectable budget per image ("Detail" / "Fast").
- Cropping, and several images per message.
- PDF with images.
- Voice dictation with the model's own audio input (16 kHz, up to 30 s, RECORD_AUDIO permission).
- Digits self-test at startup. With MedGemma 2 it was exact on GPU, but it serves as a guard against new versions
  of the model or the runtime.

## 10. Pending

- **Follow-ups in a chat with an image** (section 6): without the guide line, the reasoning ignored the question
  and contradicted the first answer. Repro: attach `bench/hemograma.jpg` with «Interpretá este análisis de
  laboratorio: qué valores están fuera de rango, qué cuadros sugieren en conjunto y qué estudios o consultas
  convendría hacer.» ("Interpret this lab report: which values are out of range, what conditions they suggest
  taken together, and which tests or consultations would be advisable.") and then ask «¿Qué estudios pedirías
  primero y por qué?» ("Which tests would you order first, and why?") (GPU, seed 0; bench test `sg_app`). With
  the line it came out fine (`sg_guia`).
  - SG2 is still missing: without NoRepeatNgram and with another seed.
  - More follow-ups and questions about the image itself still need testing. First: the pneumonia X-ray and a
    targeted follow-up question («¿Hay alguna opacidad o consolidación en la base derecha?», "Is there any
    opacity or consolidation at the right base?"), with and without the guide line. There, the first answer is
    the false negative and the guide line asks the model to build on it.

- **Seeing the pneumonia on the phone.** Vision on CPU with text on GPU (bench H, 2026-12-05) does not fit in
  memory either: the process died after 15 s, while encoding the first image, with `lmkd` having nothing else
  left to kill ("No processes to kill with adj score >= 201"), same as configuration C. Still to try: the
  targeted question on the GPU (on the laptop CPU it found the lesion 1/1, with no false positive) and, if it
  works, offering it as a "second look" for X-rays.
- On the phone, with the app: a second message with another image in the same `Conversation` (is
  `maxNumImages` per message or per conversation?); what happens when the 8192-token window fills up; digits
  with the app's sampler (the 30/30 was with greedy). These are bench configurations E (without
  `rx_think`/`normal_think`, already measured), E1 and F; `conv_2img` and `think_filter` have to be redone with
  reasoning set in the first message.
- **X-rays with known diagnosis** (phase 0, item 4): this is what is missing to decide what is promised with
  images.
- Whether `ExperimentalFlags.visualTokenBudget` can be changed between conversations without reloading the engine
  (8 s). In 0.20.1 it works when set before creating the `Engine`: at 280 the X-ray took 269 prefill tokens with
  the model card prompt, versus 1090 at 1120.
- Whether the MedGemma 2 bundle includes the MTP drafter (speculative decoding) and how much it speeds things up
  on the S25.
- Whether the forced R8 8.13.25 is still needed with 0.20.1 (the bench builds with it).

## Sources

- https://ollama.com/library/medgemma2
- https://huggingface.co/google/medgemma-2-E4B-it
- https://huggingface.co/litert-community/medgemma-2-e4b-it-litert-lm
- https://developers.google.com/edge/litert-lm/models/medgemma-2
- https://developers.google.com/health-ai-developer-foundations/terms
- https://developers.google.com/health-ai-developer-foundations/prohibited-use-policy
- https://github.com/google-ai-edge/LiteRT-LM/issues/4001 · /4825 · /4749 · /4211
- https://github.com/google-ai-edge/LiteRT-LM/releases/tag/v0.20.1
- https://huggingface.co/ggml-org/medgemma-2-E4B-it-GGUF
- https://github.com/google-ai-edge/gallery/issues/1622
- Test X-ray: "X-ray of lobar pneumonia.jpg", Mikael Häggström, CC0 (Wikimedia Commons), with the arrow erased by
  `scripts/prueba_vision/borrar_flecha.py`.
- Normal control X-ray: "Normal posteroanterior (PA) chest radiograph (X-ray).jpg", Mikael Häggström, CC0
  (Wikimedia Commons; 21-year-old woman), converted to grayscale and downscaled to 1119×1280
  (`scripts/prueba_vision/rx_normal_cc0.jpg`).
