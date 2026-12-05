# Developing MiDoc

MiDoc runs MedGemma 2 E4B (`medgemma-2-e4b-it.litertlm`) on the phone through LiteRT-LM, with text and images and
without retrieval (no RAG). It grew out of the author's earlier, unpublished prototype, an on-device Gemma 4 E4B
chat with RAG. From it MiDoc kept the engine and its workarounds, the history, the export and the UI, and it dropped
the RAG and Gemini Nano. Every measurement behind the design is in [ANALYSIS.md](ANALYSIS.md): read it before you
change the engine.

**The comments in the source code are in Spanish.** Identifiers are a mix of Spanish and English. Comments that cite
`../IA`, or its `CLAUDE.md`, mean that earlier prototype, which is not published:
[ANALYSIS.md, section 5](ANALYSIS.md#5-what-is-reused-from-the-earlier-prototype) lists what came from it.

Only one phone has been used for development and testing: a Samsung Galaxy S25 Ultra (Snapdragon 8 Elite, 12 GB),
over wireless adb.

## Build and install

```bash
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk   # always -r: see below
adb shell am start -n ar.com.mt0.midoc/.MainActivity
adb logcat -d -s MiDoc:* GemmaEngine:*
```

- **Always install with `-r` and never uninstall** a copy that has the model: uninstalling deletes `files/models/`
  (4.7 GB) and every conversation.
- Toolchain: AGP 8.6.1, with R8 8.13.25 forced in the root buildscript · Kotlin 2.3.21 with the Compose compiler
  plugin · compileSdk and targetSdk 35 · minSdk 31 · arm64-v8a only · Compose BOM 2024.10.01 · coroutines forced to
  1.11.0 · `litertlm-android` **0.20.1**, the oldest version that loads the MedGemma 2 bundle · JDK 17 · Gradle 8.7.
- **Do not add `material-icons-extended`.** Without minification it adds 44 MB of dex (the APK went from 54 to
  85 MB). Icons missing from `material-icons-core` are drawn as paths in `ui/Iconos.kt`.
- No R8 minification: the APK size comes from the native libraries, not from the dex.
- Incremental packaging doesn't shrink the APK when entries are removed. To measure its size, delete the APK and
  build again.
- Permissions: `INTERNET` is removed in the manifest (`tools:node="remove"`). `litert-api` 2.4.1, a dependency of
  LiteRT-LM, brings Play Asset Delivery and WorkManager, which add `FOREGROUND_SERVICE(_DATA_SYNC)`, `WAKE_LOCK`,
  `ACCESS_NETWORK_STATE` and `RECEIVE_BOOT_COMPLETED`. None of them gives network access. If you remove them, test
  on a phone first, because WorkManager initializes itself through androidx.startup.

### Release builds

```bash
./gradlew assembleRelease     # → app/build/outputs/apk/release/MiDoc-v<versionName>.apk
```

The release is signed when `keystore.properties` exists at the project root (it is git-ignored), or when you pass
another file with `-Pfirma=/path/to/file`:

```properties
storeFile=/path/to/upload.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Without one, the APK comes out unsigned. `BenchActivity` is declared only in `app/src/debug/AndroidManifest.xml`, so
release builds don't have it.

`-Pprueba` builds the same app as `ar.com.mt0.midoc.prueba`, and names the release file `-prueba`. It installs next
to an existing MiDoc with its own empty history, which is how you test a release on a phone that already has a debug
build: APKs with different signatures don't install over each other.

### Loading the model on a debug build

```bash
M=medgemma-2-e4b-it.litertlm
adb push $M /data/local/tmp/
adb shell run-as ar.com.mt0.midoc mkdir -p files/models
adb shell run-as ar.com.mt0.midoc cp /data/local/tmp/$M files/models/
adb shell rm /data/local/tmp/$M
```

`run-as` only works with debuggable builds. With a release build, use *Import model* in the app.
`scripts/banco/bajar_medgemma2.sh` downloads the file and verifies it. It needs a Hugging Face token whose account
has accepted the HAI-DEF terms. The app also imports any other `.litertlm` from the menu, such as Gemma 4 E4B. On
the CPU there is no vision.

## Architecture

Code in `app/src/main/java/ar/com/mt0/midoc/`:

- `llm/GemmaEngine.kt`: the engine.
  - One `Engine`: text on the GPU with vision on the GPU, or, if that fails, text only on the CPU.
  - **One persistent `Conversation` per chat.** It is rebuilt with `initialMessages` (text only, trimmed to the
    budget) when the chat changes, after an error or the watchdog, when the system prompt changes (a language
    switch), or when the next turn would not fit in the 8192-token window. In that last case it emits
    `Delta.Reiniciada`, and the view model shows a toast if turns or images were dropped.
- `ChatViewModel.kt`: state and history.
  - Attachments (at most 2 per message) and the camera (FileProvider, `cache/camara/`).
  - Crash recovery and the load anti-loop.
  - Repetition detection, both consecutive and the same line five times, in the reasoning and in the answer.
  - Export, the debug intents, and the choice of prompts by language.
  - A failed answer (a loop, an empty answer, the watchdog) is never fed back to the model. The conversation is
    discarded (`descartarConversacion()`), and when it is rebuilt, `historialPara` leaves out that question and that
    answer. Otherwise the model kept following its own loop.
- `ChatHistoryStore.kt`: SQLite `chats.db`, version 2.
  - Tables `chats` and `messages`. A message has `thought`, `images` (a JSON array of file names in
    `files/imagenes/`) and `fallida`, a flag for a failed answer.
  - Deleting a chat returns its images, so they can be deleted too.
  - Builds older than 0.2.0 can't open a version 2 database: SQLiteOpenHelper refuses downgrades.
- `ImagePrep.kt`: decodes any Uri with ImageDecoder (which applies EXIF rotation), scales it down to at most 2.6 MP
  and 2048 px, and saves it as JPEG at quality 92.
- `ChatExporter.kt`: exports a chat to Downloads through MediaStore, without the reasoning.
  - PDF, with images.
  - DOCX, text only. Right-to-left paragraphs are marked `w:bidi`.
- `Texto.kt`: `limpiarLatex()`. The model sometimes writes `$\times 10^3$`.
- `Txt.kt`: a string resource plus its arguments, resolved in Compose. This way the status line and the loading
  texts follow a language change, which recreates the activity while the view model survives.
- `ui/ChatScreen.kt`: the chat screen.
  - Drawer, top bar (taps on the title) and the language dialog.
  - Bubbles, with the user's images inside their bubble and the question below.
  - Foldable reasoning and the input bar.
- `ui/Markdown.kt`: Markdown, including lab tables. If even the longest word of each column doesn't fit across the
  screen (as on an S25 with a 1.3 font scale), the table drops to `bodySmall`. If it still doesn't fit, it scrolls
  sideways.
- `ui/Imagenes.kt`: thumbnails and a zoomable viewer.
- `ui/Acerca.kt`: *About* and the medical disclaimer.
- `ui/Tema.kt`: light and dark schemes in indigo, cyan and rose. The icon's burgundy comes from the rose `tertiary`.
  `LogoMiDoc` draws the two layers of the adaptive icon scaled 1.5×, like the launcher.
- `EasterEgg.kt`: the easter egg. `BenchActivity.kt`: the phase-0 benchmark, debug builds only.

## LiteRT-LM 0.20.1 notes

These were verified with `javap` and on the phone; the documentation doesn't always match.

- `Conversation.sendMessageAsync(Contents, MessageCallback, …, noRepeatNgramConfig, …, maxOutputToken,
  thinkingConfig, …)`. The parameter is **`maxOutputToken`** (singular), and the per-message cap works.
- **The first message of a conversation fixes the reasoning mode**: its `ThinkingConfig`, or the
  `ConversationConfig`'s if the message has none.
  - After that, the per-message `ThinkingConfig` is ignored both ways. Off → on doesn't reason, and on → off → on
    reasons all three times (benchmarks TK and TK2).
  - So the mode is part of the conversation's identity (`convThink`). If it changes, the conversation is rebuilt,
    unless it already has images (`convImages`). Then it keeps reasoning, because rebuilding it as text would lose
    the images.
  - The conversation and the message always carry the same value.
- **Reasoning budget**: `ThinkingConfig(enable, thinkingTokenBudget)`. MedGemma 2 respects it (benchmark TB):
  LiteRT-LM forces the end of the reasoning (`ThinkingBudgetConstraint`) and the model still answers, in the first
  turn and later ones.
  - Reasoning also spends `maxOutputToken`. Without a budget, one follow-up reasoned in a loop (the list of values
    of a lab report, 16 times) until it used up 3584 tokens, and it never answered.
  - The app's `THINK_BUDGET = 1536` is a **backstop**. With it, that follow-up did answer, but it inherited the
    broken reasoning's error ("glucose 131: normal", the opposite of its first answer). That is why the line-repeat
    detector cuts a reasoning loop first, with no answer and a notice.
  - Output caps: `MAX_OUT_TEXT = 2048` and `MAX_OUT_THINK = 3584`.
- `isAlive` is a property, not a function. Also available: `getTokenCount()`, `cancelProcess()` and `clone()`.
- `ConversationConfig(systemInstruction = Contents.of(...), initialMessages = List<Message>, samplerConfig,
  thinkingConfig, …)`.
- `ExperimentalFlags.visualTokenBudget` is **global**: it is set before the `Engine` is created. The app uses 1120
  tokens per image; at 280 the image takes about 1 s but loses detail. It needs `@file:OptIn(ExperimentalApi::class)`.
- **Reasoning arrives in `message.channels["thought"]`**, in English, usually 2000–3000+ characters. The text
  arrives as `Content.Text`.
  - On the S25's GPU, an X-ray with reasoning takes about 100 s, 15 s of them before the first token (the image).
    A short text question goes from 13 to 27 s.
  - Reasoning doesn't stay in the context: `getTokenCount()` doesn't count it.
- With reasoning, the model once wrote "3,150 mg" with an English thousands separator, which a Spanish reader takes
  as 3.15 mg. The system prompt asks for computed amounts without a thousands separator. It does not ask the model
  to reformat transcribed values, so it won't distort them.
- Images: `Content.ImageBytes(bytes)` goes **before** the `Content.Text`. `maxNumImages = 4` in the `EngineConfig`.
- `cacheDir`: `cache/lrt-gpu-gpu-default` holds the compiled GPU kernels. The first load without it is slower.
- Workarounds inherited from the earlier prototype. Don't touch them without measuring:
  - The turn semaphore is released only in `onDone`/`onError`.
  - The watchdog starts *before* the send: 120 s to the first token, 30 s between tokens.
  - The send runs on its own daemon thread.
  - **Never call `close()` from the callback.**
  - The `generating` flag allows crash recovery: two crashes in a row shrink `ctx_limit` to 3/4.
  - The load anti-loop switches model, or moves to the CPU, after two failures.
  - Changing the model or the accelerator restarts the process.
- **With the screen off, or the app in the background, Android freezes the process.** Generation stops completely
  and resumes when the user comes back.
  - The watchdog used to cut those answers at unlock.
  - The fix: `keepScreenOn` while answering, and the watchdog allows extra time when its own tick arrives more than
    15 s late (`FREEZE_GAP_MS`).
  - Verified with a 15-minute freeze behind the lock screen: after unlocking, the answer continued and finished.
  - Generating in the background would need a foreground service with a wake lock, which MiDoc doesn't have.
- Testing over adb: on a phone with a secure lock screen, `wm dismiss-keyguard` doesn't unlock it. If the screen
  turns off between steps, the app freezes behind the lock until someone unlocks the phone.
- The sampler is top-k 40, top-p 0.9, temperature 0.45 and `NoRepeatNgramConfig(24, 512)`, with seed 0 (the
  `SamplerConfig` default). The same state gives the same output, character for character. Numbers were copied
  exactly on the GPU up to 5400 tokens of context (30/30).

## Clinical design decisions

Don't change these without measuring.

- **Always reason in a chat with images.**
  - Without reasoning, MedGemma 2 called a pneumonia X-ray "normal" in 15 of 15 runs.
  - With reasoning it saw the opacity in 3 of 3 runs on a laptop CPU, but **on the phone's GPU it still said
    "normal" (0 of 3, seeds 7/11/23)**. The normal control X-ray came out right on both.
  - Reasoning stays on anyway: it doesn't make things worse and adds about a minute. The warning is mandatory.
  - In text-only chats reasoning is optional: the *Reasoning* chip, preference `razonar_texto`. It is locked on once
    the chat has images.
  - See [ANALYSIS.md](ANALYSIS.md) §3.
- **Text follow-ups in a chat with images get a guide line before the question.** It is `GUIA_SEGUIMIENTO`: in
  Spanish, «(Seguimiento: respondé esta pregunta concreta apoyándote en tu respuesta anterior, sin volver a
  interpretar todo el análisis.)», which means "(Follow-up: answer this specific question building on your previous
  answer, without interpreting the whole report again.)".
  - Without it (benchmark `sg_app`, identical to the app), the reasoning for "Which tests would you order first, and
    why?" re-read the lab report from scratch. It took the glucose of 131, the HbA1c of 7.1 % and the LDL of 162 as
    normal, the opposite of its first answer, and fell into a loop.
  - With it (`sg_guia`) the answer was right, and the app's answer came out identical.
  - That is one case and one seed: see [ANALYSIS.md](ANALYSIS.md) §6 and §10.
  - **Careful with X-rays.** The guide line is also added to their follow-ups. There, the first answer is the known
    false negative ("normal"), and the line asks the model to build on it. A pointed question about the image could
    come out worse. Not measured.
- The medical disclaimer must be accepted on first use (`aviso_ok`), and every answer about an image carries a fixed
  footer: a "normal" from the model rules nothing out.
- Vision on the CPU is not viable: Samsung's Heimdall kills apps above 6 GB of anonymous memory. There is no NPU
  build of this model for the S25's chip.

## Translations

- `res/values/` is English, the default. `res/values-es/` is the original Spanish (Argentina), which gives
  Argentina's emergency numbers (107 and 911). There are nine more: pt, fr, de, it, ru, zh-CN, ja, ar and hi. All of
  them except Spanish were translated with AI assistance and have not been reviewed by native speakers.
- **The model's prompts follow the interface language.** Each `strings.xml` holds its own language code in
  `codigo_idioma`, and `ChatViewModel.prompts()` uses it to choose the prompts.
  - For Spanish, the original prompts: `SYSTEM_PROMPT`, `PROMPT_SOLO_IMAGEN` and `GUIA_SEGUIMIENTO`. These are the
    measured ones. `SYSTEM_PROMPT` must stay byte-identical to `SYSTEM_APP` in `scripts/banco/make_plan.py`.
  - For every other language, an English version (`systemPromptEn`, `PROMPT_SOLO_IMAGEN_EN`,
    `GUIA_SEGUIMIENTO_EN`) that asks the model to answer in that language. The language's English name comes from
    `IDIOMA_EN`.
  - Only the Spanish prompt warns about the decimal comma.
- The language is changed from the menu (Android 13+, `LocaleManager`) or from Android's per-app language settings.
  Changing it recreates the activity, while the view model survives. The next question rebuilds the conversation,
  because its system prompt changed.
- Failed answers are stored with the `fallida` flag, so they are recognized in any language. Rows from version 1 of
  the database are still recognized by their Spanish notes (`DETENIDA_V1`, `NOTAS_DE_FALLA_V1`).
- **Right-to-left.** The interface mirrors itself in Arabic (`supportsRtl`). Message text does not follow the
  interface: answers, questions and reasoning take the direction of the script that dominates them
  (`direccionDe()` in `ui/Markdown.kt`), and each paragraph is decided on its own. So an English answer stays
  left-to-right with the app in Arabic, and an Arabic answer that starts with "HbA1c" stays right-to-left.
- **To add a language:**
  1. Copy `values/strings.xml` to `values-xx/strings.xml` and translate it. The comments in the English file explain
     each string: keep the placeholders and the `\n`, follow the CLDR plural rules, and leave MiDoc, MedGemma, GPU,
     CPU and `.litertlm` untranslated.
  2. Set `codigo_idioma` to the language code.
  3. Add the locale to `res/xml/locales_config.xml`, to `resourceConfigurations` in `app/build.gradle`, to `IDIOMAS`
     in `ui/ChatScreen.kt`, and to `IDIOMA_EN` in `ChatViewModel.kt`.
  4. Run `python3 -I scripts/i18n/check_strings.py` and `./gradlew lintDebug`.

## Debugging over adb (debug builds only)

```bash
adb shell am start -n ar.com.mt0.midoc/.MainActivity --ez acerca true     # opens About
adb shell am start -n ar.com.mt0.midoc/.MainActivity --ez huevo true      # opens the easter egg
adb shell am start -n ar.com.mt0.midoc/.MainActivity --es adjuntar bench/rx.jpg \
    --es preguntar "Chest X-ray: what do you see?" [--ez razonar true] [--el chat 4]
# image paths are relative to files/, separated by commas; --el chat opens that chat before asking
```

If the model is still loading, the question waits until loading ends. The SharedPreferences file `midoc` holds
`model`, `use_cpu`, `ctx_limit`, `generating`, `gen_crashes`, `model_loading`, `load_fails`, `aviso_ok` and
`razonar_texto`.

## Benchmark (phase 0)

`BenchActivity` runs the plans in `scripts/banco/`. It has no launcher icon and only exists in debug builds. See
[its README](../scripts/banco/README.md). Run it with `adb shell am start -n ar.com.mt0.midoc/.BenchActivity …`, or
through `scripts/banco/en_telefono.sh <model> <budget> <configs>`. Collect the results with `esperar_y_bajar.sh` and
score them with `puntuar.py`. These were measured on 2026-12-05:

- `TK` and `TK2`: where reasoning is requested. The first message fixes the mode.
- `TB`: the reasoning budget, which the model respects.
- `SG1`: the lab-report follow-up that the app reasoned in a loop. Identical to the app, it fails character for
  character; with the guide line, it comes out right.
- `E2`: an X-ray with reasoning on the GPU (0/3) and the normal X-ray.
- `H`: text on the GPU and vision on the CPU. It died from lack of memory while encoding the first image. Don't run
  it again.

Before each configuration the benchmark waits, up to 6 minutes, until the battery is below 35 °C. That is not a
hang.

Still pending:

- `E`: two images in one conversation, filtering the reasoning out of the KV cache, and numbers with the app's
  sampler. `conv_2img` and `think_filter` request reasoning per turn, so they have to be redone with the mode fixed
  in the first message.
- `E1`: `conv_2img` with `maxImages 1`, to see whether the limit is per message or per conversation.
- `F`: filling the 8192-token window.
- `SG2`: the same follow-up without NoRepeatNgram and with seed 7.

The raw results (`scripts/banco/resultados/`, `scripts/prueba_vision/resultados/`) are not in the repository.

## Icon and easter egg

- The adaptive icon (background, foreground and monochrome layers) is a filled chat bubble in the burgundy of the
  chat's image warning.
  - That warning (`AvisoImagen`) uses `tertiaryContainer` #881337 at 60 %, which looks like #5F1A38 on screen.
  - The bubble's border is #FDA4AF (`tertiary`, the warning's triangle). The ECG trace is #FFE4E6
    (`onTertiaryContainer`), with a glow, over an almost black wine background.
  - Everything stays inside the safe circle.
  - The vectors in `res/drawable/ic_launcher_*.xml` were generated by a script that is not in this repository, so
    edit the vectors directly.
- One tap on the title opens *About*, after 550 ms. **Six taps within 1.5 s** open the easter egg.
- The easter egg is a full-screen patient monitor:
  - lead II ECG and pleth with a sweep bar, at 50 bpm;
  - the signature's "lub-dub" falls right after the R wave and at the end of the T wave;
  - sparks and a soft beep on each R wave, synthesized with AudioTrack;
  - a starfield;
  - no flat line and no alarms.
