# Local training and evaluation

The Android app contains a task-specific GGUF LoRA, a compact table of Korean character features, an immutable prompt and offline explanations. The base GGUF is installed separately. The app works without training tools and offers a manual picker even without the base.

## What the model learns

The allowed answers are the 24 single tokens in [issue_ids.txt](issue_ids.txt). The prompt ends at the start of the JSON value. Training scores only those tokens at the last real position. No decoder output is interpreted as a number, filename, printer command or instruction. The app handles ‘other’ as a request to clarify. The optional setting changes are defined in [AdvisorLogic.kt](../../android/app/src/main/java/com/ashcastle/duckyslicer/AdvisorLogic.kt).

[model.py](model.py) loads the exact Unsloth Q4_K_M that Android uses. It dequantizes those frozen base values into FP16 for MLX, freezes all base parameters and trains attention LoRA matrices. MLX and llama.cpp can differ slightly in arithmetic. Each training stage selects its checkpoint by development accuracy and uses loss to break ties. The inference benchmark uses the exported adapter and the original quantized weights. Repeating the fit on different hardware or library versions need not produce identical bytes.

[korean.py](korean.py) uses unique Korean seed examples before template augmentation. It fits a regularized linear correction on character and decomposed Hangul n-grams and stores signed 8-bit coefficients. Both implementations use the same compact key and keep the full question for the LLM. The lexical signal can focus on a new symptom following a contrast clause. Its contribution per class is bounded to −1.2 through +1.8. English-only inputs bypass it. A small first-versus-second margin prompts a choice. These scores are not probabilities.

## Data boundaries

- [sources.json](sources.json) identifies GitHub revisions and file hashes, repository notices, article DOIs and author credits. The article records are checked against the license for the version of record in Crossref. The cache contains metadata for the articles. No article text or figures go into the examples.
- [evidence.tsv](evidence.tsv), [measured.tsv](measured.tsv), [studies.tsv](studies.tsv) and [faults.tsv](faults.tsv) contain issue ID, one or more references, a check ID and newly written Korean and English examples. Only issue IDs are labels for training. A check ID documents the reasoning behind an example. It is never a command. Rows are not all independent reports.
- The 42 selected first-column entries from William Tinney’s [Diagnostic Matrix](https://github.com/Tinman-FP/tinmans-tuning-guide/blob/018857a8247e389369780cd74ad6ff78fd54c0dc/guide/diagnostic-matrix.md) are used under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The corpus builder adds labels, variations and context. Attribution and changes are recorded in [SOURCES.txt](../../android/app/src/main/assets/advisor/SOURCES.txt). Retain these credits when sharing derived material.
- X refers to a matrix line. H and D identify trouble topics in the Kang et al. and Brion indexes. T identifies Tinney guide chapters. G, K, M and V point to technical references. J points to fault descriptions in the Szydlo et al. data repository. A suffix such as `@133` is a one-based line number in the pinned source. P entries reference articles.
- Short control names are cross-checked against the OrcaSlicer, Cura and Bambu Studio Korean catalogs. Source code, third-party linked guides, individual conversations, Reddit posts, printer files, sensor logs and photos are excluded from training.
- The checked-in [synthetic-ko.tsv](synthetic-ko.tsv) is a selected subset of candidate questions generated locally. Its columns are issue, style number and utterance. To inspect the generation method, use `fetch_inputs.py "$LAB" --include-teacher` then `synthesize.py "$LAB"` with the virtual environment below. This optional step adds a 2.26 GB local model. Never automatically promote its output to the training split.
- The complete training JSONL and the manifest are generated inside the local workspace. Every example retains a source family and an augmentation flag. The NFKC, alphanumeric, case-folded keys of the development and evaluation sets are excluded. The two development sets contain 144 short and 48 contrast cases. The two separately stored evaluation sets contain 216 mixed-language and 120 colloquial Korean cases. These are authored examples. Exact normalized exclusion does not imply independent field data or semantic deduplication.

## Reproduce on Apple Silicon

Run the following blocks from the repository root in the same shell. They require Python 3.12, uv, CMake, Ninja, the Command Line Tools and a GPU with MLX support. Use a new lab directory for each reproduction. Use network access for the pinned runtime, package installation and source fetch. All model fitting and scoring run locally.

```sh
export LAB="$PWD/build/advisor-reproduction"
export HF_HUB_DISABLE_TELEMETRY=1 DO_NOT_TRACK=1 HF_HUB_OFFLINE=1 TOKENIZERS_PARALLELISM=false
mkdir -p "$LAB"
uv venv --python 3.12 "$LAB/venv"
. "$LAB/venv/bin/activate"
python tools/prepare_assistant.py --host
. native/assistant/sources.env
uv pip install -r tools/advisor/requirements.txt "build/duck-assist/src-$LLAMA_CPP_SHA256/gguf-py"
python tools/advisor/fetch_inputs.py "$LAB"
python tools/advisor/fetch_inputs.py "$LAB" --offline
```

The selected adapter was trained in two stages on an Apple M1 Max. Use one base file for both stages. The first stage uses 11,703 training examples. The second stage continues from the selected second epoch with a new optimizer schedule on a superset of 12,887 rows, including 10,283 Korean rows. It adds faults, resolved symptoms and context variants. Do not sum these dataset sizes.

```sh
python tools/advisor/build_corpus.py "$LAB" --before-nuance
python -u tools/advisor/train.py "$LAB" "$LAB/r6" --depth 24 --targets q_proj,k_proj,v_proj,o_proj --lr 0.000095 --epochs 4 --dropout 0.09 --batch 32
python tools/advisor/build_corpus.py "$LAB"
python -u tools/advisor/train.py "$LAB" "$LAB/selected" --init "$LAB/r6" --depth 24 --targets q_proj,k_proj,v_proj,o_proj --lr 0.000035 --epochs 2 --dropout 0.1 --batch 32 --seed 1207
python tools/advisor/korean.py "$LAB/corpus" "$LAB/selected"
```

[training.json](training.json) includes the parent checkpoint hash, history and selected epochs. The first pass completed four epochs and retained epoch two. The continuation completed two epochs and retained epoch two. Both stages train 1,966,080 parameters. The final corpus was built from 2,251 distinct normalized seeds. [corpus.json](corpus.json) records the seed counts and split hashes. [korean.json](korean.json) records the 1,600 original Korean samples and 10,268 retained features.

For package selection we compared the exported adapters with the Korean correction on the two development sets. The first stage ranked the gold class first on 182 of 192 cases, with 42 of 48 on the contrast set. The continuation scored 181 of 192 with 44 of 48 on contrasts. Among non-abstaining predictions with a score gap of at least 2.5, the first stage matched 131 of 132 and the continuation matched 136 of 136. We preferred the continuation for contrast handling and fewer direct errors on development data. The small differences do not establish field performance. The separate service report measures errors on the held-out inputs.

Inspect the development scores and compare the model and its reference Korean correction locally. The short-prompt base and the label-described base can be run by omitting the adapter and choosing the prompt.

```sh
cut -f2- tools/advisor/dev.tsv | DUCKY_EVAL_GPU=1 build/duck-assist/host/duck_assist \
  "$LAB/Qwen3-0.6B-Q4_K_M.gguf" android/app/src/main/res/raw/diagnosis.txt \
  "$LAB/selected/advisor.gguf" > "$LAB/dev.log"
python tools/advisor/score.py --data tools/advisor/dev.tsv --signals "$LAB/selected/korean.bin" "$LAB/dev.log"
```

Only when intentionally replacing the shipped adapter, run `python tools/advisor/package_adapter.py "$LAB" "$LAB/selected"`. This copies the adapter, the Korean table, the explanations, the source notices and their records and updates the pinned Kotlin digests. Run `python tools/advisor/verify_package.py` and regenerate the evaluation report before distributing the new package.

## Install a local Android preview

Use the full DuckySlicer checkout with its Android build prerequisites. The following optional init script builds the optimized ARM64 app with the local Android debug key and the launcher label **DuckySlicer AI**. Its application ID ends in `.workbench` so it can be installed alongside the regular app. The two apps store their projects separately. The preview uses a separate output tree and must stay out of production signing and distribution.

```sh
(cd android && ./gradlew --dependency-verification=strict \
  -I ../tools/advisor/workbench.init.gradle \
  -Pduckyslicer.versionName=0.2.0-workbench -Pduckyslicer.versionCode=20261220 \
  :app:assembleRelease)
apk=build/mobile-review/optimized/outputs/apk/release/app-release.apk
python3 tools/verify_apk.py --require-runtime-profiles "$apk"
python3 tools/advisor/verify_package.py "$apk"
```

After installation, open **AI** in the slicing panel. Installed model checks begin while the user is typing on Android 8.1 and later. The private service checks the file identity again at inference time. A change invalidates the in-memory stamp. No model weights are loaded in the main UI process.

## Android benchmark

Follow the project’s Android build prerequisites first. Use an ARM64 Android 16 emulator configured with 16 KiB pages and four cores. The workbench debug variant is separate from the normal app. Use a disposable instance. Supply its serial in `ANDROID_SERIAL` and the Android NDK 28.2.13676358 in `ANDROID_NDK_HOME`. The benchmark test manifest avoids providers belonging to other instrumentation packages.

```sh
(cd android && ./gradlew --dependency-verification=strict \
  -Pduckyslicer.debugApplicationIdSuffix=.workbench -I ../tools/advisor/evaluation.init.gradle \
  :app:assembleDebug :app:assembleDebugAndroidTest)
adb -s "$ANDROID_SERIAL" install -r android/app/build/outputs/apk/debug/app-debug.apk
adb -s "$ANDROID_SERIAL" install -r -t android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
```

Open **AI** in the workbench once and choose the matching base file or its download. The benchmark has no model installation path. It is gated to the workbench application ID. With the base installed, run the following commands.

```sh
python tools/advisor/evaluate_native.py --serial "$ANDROID_SERIAL" --ndk "$ANDROID_NDK_HOME" "$LAB"
python tools/advisor/evaluate_android.py --serial "$ANDROID_SERIAL" "$LAB/android"
python tools/advisor/report.py "$LAB" "$LAB/android" "$LAB/evaluation.json"
```

The native comparison stages the model, inputs, C++ evaluator and shared C++ runtime in a temporary directory on the disposable emulator. The service run sends only the two pinned fixtures through the app process and reports numeric scores, label IDs and latency. To benchmark the classifier itself, it also ranks any fixtures that the UI would block before inference and flags them separately. Only aggregates belong in [evaluation.json](evaluation.json). The ranking metrics include the unknown label. A top-two match does not imply the app displayed two choices. The character-only reference uses the same ridge model on Korean inputs, without clipping its output or adding LLM scores. The overlap audit checks exact normalized text and the maximum Jaccard similarity of character trigrams with any training example. It does not measure semantic overlap. Timing on the development machine is not representative of a physical phone.
