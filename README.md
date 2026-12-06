# MiDoc

**A medical chat that runs Google's MedGemma 2 entirely on an Android phone: text and images, no internet, no servers.**

> [!WARNING]
> **MiDoc is not a medical device and does not give medical advice.** It is an experimental tool for study and
> reference. The model can be wrong, miss important information or make it up. With images it can miss a lesion:
> in our tests it called a chest X-ray with pneumonia "normal", so **a "normal" from the model rules nothing out**.
> Do not use MiDoc to make clinical decisions. In an emergency, call your local emergency number.

▶ **[Watch the 3-minute demo](https://github.com/mostro3000/MiDoc/releases/download/v0.2.0/MiDoc-demo.mp4)**
· ⬇ **[Download the APK](https://github.com/mostro3000/MiDoc/releases/latest)**

<p align="center">
  <img src="docs/images/home.png" width="200" alt="Home screen with three suggested questions">
  <img src="docs/images/lab-report.png" width="200" alt="Answer about a photo of a lab report, with a table of the out-of-range values">
  <img src="docs/images/image-warning.png" width="200" alt="The warning under every answer about an image">
  <img src="docs/images/arabic.png" width="200" alt="The interface in Arabic, laid out from right to left">
</p>
<p align="center"><sub>Galaxy S25 Ultra. The lab report in the demo is synthetic.</sub></p>

## What it does

- **Chat with MedGemma 2 E4B**, Google's medical model built on Gemma 4, running on the phone's GPU through
  [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM). The model never leaves the phone and neither do your
  questions.
- **Images**: attach up to two per message (lab reports, prescriptions, X-rays, skin) from the gallery or the
  camera, or send one to MiDoc from another app with *Share › Ask MiDoc*. Each image is read at 1120 tokens. With
  images MiDoc always lets the model reason before it answers, shows that reasoning folded above the answer, and
  puts a warning under every answer about an image.
- **Reasoning** for text questions is optional: the *Reasoning* chip next to the input. It is slower and often
  more careful.
- **Conversations** are saved on the phone. You can reopen and continue them, delete them, or export one to
  **PDF** (with its images) or **Word** (text only) in Downloads.
- **11 languages**: English, Español, Português, Français, Deutsch, Italiano, Русский, 简体中文, 日本語, العربية and
  हिन्दी. The model is asked to answer in the language of the interface.
- **Private by design**: the app has no internet permission, and Android backup and device-to-device transfer
  are turned off (see [Privacy](#privacy)).

## Limitations: read before using it

- **Not clinically validated.** Google presents MedGemma as a starting point for developers: its outputs are not
  meant to directly inform diagnosis, management or treatment, and they need independent verification. The
  quantized on-device model was not evaluated by Google.
- **It can miss findings in images.** On a chest X-ray with right-middle-lobe pneumonia, the on-device model
  answered "normal" in 15 of 15 runs without reasoning, and in 3 of 3 runs with reasoning on the phone's GPU. With
  reasoning on a laptop CPU, it did see the opacity in 3 of 3 runs. It did not invent findings on a normal X-ray.
  These are only two images, so its sensitivity and specificity are unknown. Details are in
  [docs/ANALYSIS.md](docs/ANALYSIS.md).
- **Languages other than Spanish were not evaluated.** MiDoc was developed and measured with Spanish prompts. In
  every other language, the model gets an English version of the prompt that asks it to answer in that language.
  Google's own evaluations of MedGemma used mostly English prompts.
- **The translations are machine-made.** The interface was written in Spanish (Argentina). The English text and
  the other nine languages were translated with AI assistance and have not been reviewed by native speakers or by
  clinicians. Corrections are welcome.
- **The Spanish interface gives Argentina's emergency numbers** (107 and 911). The other languages say "your local
  emergency number".
- **Tested on one phone only**: a Samsung Galaxy S25 Ultra (Snapdragon 8 Elite, 12 GB of RAM).

## Requirements

- Android 12 or newer on a 64-bit ARM phone (arm64-v8a).
- A GPU that LiteRT-LM can use. Without one, MiDoc falls back to the CPU: text only, no images, and slower.
- About 5 GB of free storage for the model, plus another 4.7 GB while it is being imported.
- 12 GB of RAM is recommended. On the S25 Ultra the model takes about 1 GB of app memory plus about 4.5 GB of GPU
  memory.
- To change the language from inside the app you need Android 13 or newer. On Android 12, MiDoc follows the
  system language.

## Install

1. Download `MiDoc-v0.2.0.apk` from [Releases](https://github.com/mostro3000/MiDoc/releases/latest) and install it.
   Android will ask you to allow installs from your browser or file manager.
2. Get the model. MedGemma 2 is distributed by Google under the
   [Health AI Developer Foundations terms of use](https://developers.google.com/health-ai-developer-foundations/terms),
   and it is **not** included in the APK or in this repository. Sign in to Hugging Face, open
   [litert-community/medgemma-2-e4b-it-litert-lm](https://huggingface.co/litert-community/medgemma-2-e4b-it-litert-lm),
   accept the terms (access is granted right away) and download `medgemma-2-e4b-it.litertlm` (4.69 GB) to the
   phone's **Download** folder.
3. Open MiDoc. It shows **Model missing**: tap **Import model from Downloads…** and pick the file. MiDoc copies it
   into its private storage and restarts. After that you can delete the downloaded copy.
4. Read and accept the medical disclaimer.

## Using it

- Type a question and send it, or tap the attach button to add a photo from the **Gallery** or the **Camera**.
  You can also send an image from another app with *Share › Ask MiDoc*. A question about an image is optional.
- The answer appears as it is written. While the model reasons you see *Reasoning… (N words)*: tap it to read the
  reasoning. *Stop* ends an answer early.
- Ask follow-up questions in the same conversation. The model remembers it up to its 8192-token context. When the
  conversation no longer fits, MiDoc keeps the most recent turns and lets you know.
- Answers take time. In the demo, on the S25 Ultra with battery saver on, a text question without reasoning took
  under a minute, the photo of a lab report about two minutes with its reasoning, and a follow-up question in that
  chat three and a half minutes, most of it reasoning. Longer answers take longer. MiDoc keeps the screen on while it answers. If
  you leave the app, the answer pauses until you come back.
- The menu (☰) has your conversations, *New conversation*, *Export*, *Delete*, the *Medical disclaimer*, *About
  MiDoc* and *Language*. Under *Model* you can choose the model and the accelerator (GPU or CPU), or import another
  `.litertlm` model, such as Gemma 4 E4B, for comparison.

## Privacy

- The app has **no `INTERNET` permission**, so Android does not let it open network connections. Nothing you
  type or attach is sent anywhere.
- `allowBackup="false"` and data-extraction rules keep conversations and images out of Google Drive backups and
  device-to-device transfers.
- Conversations and images are kept in the app's private storage and are deleted with the conversation or when
  you uninstall the app. Exports go to Downloads only when you ask for one.
- The LiteRT runtime brings in WorkManager and Play Asset Delivery, which add the `FOREGROUND_SERVICE`,
  `WAKE_LOCK`, `ACCESS_NETWORK_STATE` and `RECEIVE_BOOT_COMPLETED` permissions. None of them allows network
  access.

## Building from source

```bash
git clone https://github.com/mostro3000/MiDoc.git
cd MiDoc
./gradlew assembleDebug        # → app/build/outputs/apk/debug/app-debug.apk
```

You need JDK 17 and the Android SDK (platform 35). Point `sdk.dir` in `local.properties`, or `ANDROID_HOME`, to the
SDK. Release builds are signed from a `keystore.properties` file that is not in the repository: see
[docs/DEVELOPMENT.md](docs/DEVELOPMENT.md), which also explains how to load the model with `adb` on a debug build.

## Documentation

- [docs/ANALYSIS.md](docs/ANALYSIS.md): the feasibility study and every measurement made on the phone and on a
  laptop: speed, memory, number copying on the GPU, the lab report and the X-rays.
- [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md): architecture, LiteRT-LM 0.20.1 notes, the clinical design
  decisions, translations and debugging.
- [scripts/banco/](scripts/banco/README.md): the on-phone benchmark. [scripts/prueba_vision/](scripts/prueba_vision/README.md):
  the laptop vision test. [scripts/i18n/check_strings.py](scripts/i18n/check_strings.py): the translation checker.

The comments in the source code are in Spanish.

## License

MiDoc is free software: you can redistribute it and/or modify it under the terms of the GNU General Public License
as published by the Free Software Foundation, either version 3 of the License, or (at your option) any later
version. It is distributed in the hope that it will be useful, but WITHOUT ANY WARRANTY; without even the implied
warranty of MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See [LICENSE](LICENSE).

Copyright © 2026 mostro3000.

MiDoc is an independent project. It is not affiliated with or endorsed by Google. The MedGemma 2 model is not part
of MiDoc: you download it yourself, and its use is governed by Google's
[Health AI Developer Foundations terms](https://developers.google.com/health-ai-developer-foundations/terms) and
[prohibited use policy](https://developers.google.com/health-ai-developer-foundations/prohibited-use-policy).

## Credits

- [MedGemma 2](https://huggingface.co/google/medgemma-2-E4B-it) by Google, under the HAI-DEF terms (not included).
- [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) by Google, Apache-2.0.
- AndroidX, Jetpack Compose and Kotlin coroutines, Apache-2.0.
- Test images in `scripts/prueba_vision/`: two chest X-rays by Mikael Häggström, CC0 1.0, from Wikimedia Commons
  ("X-ray of lobar pneumonia.jpg", with its arrow erased, and "Normal posteroanterior (PA) chest radiograph
  (X-ray).jpg"). The lab report is synthetic, generated by `mk_img.py`.
- Demo video narration: [Phonon](https://huggingface.co/gradium/phonon-31m-en) text-to-speech by Gradium
  (`phonon-31m-en`, voice Preston), Apache-2.0.
