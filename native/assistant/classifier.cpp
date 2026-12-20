// SPDX-License-Identifier: AGPL-3.0-or-later
// Inference is a single constrained choice in {"issue":"<label>"}.
// Scoring all legal continuations in one pass avoids generating and reparsing
// arbitrary text. No model output can become a setting name, number or G-code.
#include "llama.h"
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <memory>
#include <string>
#include <thread>
#include <cstdlib>
#if defined(__ANDROID__) && !defined(DUCKY_EVAL_CLI)
#include <jni.h>
#else
#include <fstream>
#include <iostream>
#endif

namespace {
// Ordered to match the Android taxonomy and the training manifest.
constexpr const char * labels[] = {
    "bed", "string", "foot", "weak", "ghost", "over", "bridge", "top",
    "support", "step", "time", "material", "flow", "shift", "other", "extra",
    "join", "scratch", "size", "thin", "blob", "curl", "heat", "floor",
};
constexpr size_t classes = sizeof(labels) / sizeof(labels[0]);
constexpr int max_tokens = 512;
using Scores = std::array<float, classes>;
using Clock = std::chrono::steady_clock;
std::atomic<int64_t> stopped{0};

struct Stop {
    int64_t id;
    Clock::time_point until;
    static bool check(void * data) {
        const auto & task = *static_cast<Stop *>(data);
        return task.id == stopped.load(std::memory_order_relaxed) || Clock::now() > task.until;
    }
};

using Model = std::unique_ptr<llama_model, decltype(&llama_model_free)>;
using Context = std::unique_ptr<llama_context, decltype(&llama_free)>;
using Adapter = std::unique_ptr<llama_adapter_lora, decltype(&llama_adapter_lora_free)>;
using Batch = std::unique_ptr<llama_batch_ext, decltype(&llama_batch_ext_free)>;

Model open_model(const char * path) {
    static const bool ready = [] {
        // Do not send prompts, errors containing file paths or tensor data to logcat.
        llama_log_set([](ggml_log_level, const char *, void *) {}, nullptr);
        llama_backend_init();
        return true;
    }();
    (void) ready;
    auto settings = llama_model_default_params();
    settings.load_mode = LLAMA_LOAD_MODE_MMAP;
    settings.use_extra_bufts = false;
    settings.n_gpu_layers = 0;
#ifndef __ANDROID__
    if (std::getenv("DUCKY_EVAL_GPU")) settings.n_gpu_layers = -1;
#endif
    return Model(llama_model_load_from_file(path, settings), llama_model_free);
}

// The caller has already verified the exact private model file. Its vocabulary
// must encode every permitted ASCII answer as one distinct token.
bool evaluate(llama_model * model, llama_adapter_lora * adapter, const std::string & prompt, Stop & task, Scores & scores) {
    if (!model || prompt.empty() || prompt.size() > 4096 || Stop::check(&task)) return false;
    const auto * vocab = llama_model_get_vocab(model);
    if (!vocab) return false;
    std::array<llama_token, classes> ids{};
    for (size_t i = 0; i < classes; ++i) {
        const auto answer = std::string(labels[i]);
        if (llama_tokenize(vocab, answer.data(), int(answer.size()), &ids[i], 1, false, false) != 1 ||
            ids[i] < 0 || ids[i] >= llama_vocab_n_tokens(vocab) ||
            std::find(ids.begin(), ids.begin() + i, ids[i]) != ids.begin() + i) return false;
    }
    std::array<llama_token, max_tokens> tokens;
    const int count = llama_tokenize(vocab, prompt.data(), int(prompt.size()), tokens.data(), max_tokens, false, true);
    if (count < 1 || count > max_tokens || Stop::check(&task)) return false;
    auto config = llama_context_default_params();
    config.n_ctx = max_tokens;
    config.n_batch = max_tokens;
    config.n_ubatch = 96;
    config.n_threads_batch = config.n_threads = std::clamp(int(std::thread::hardware_concurrency()) - 1, 1, 4);
    config.abort_callback = Stop::check;
    config.abort_callback_data = &task;
    config.no_perf = true;

    Context ctx(llama_init_from_model(model, config), llama_free);
    if (!ctx) return false;
    if (adapter) {
        float scale = 1.0f;
        if (llama_set_adapters_lora(ctx.get(), &adapter, 1, &scale) != 0) return false;
    }
    Batch batch(llama_batch_ext_init(ctx.get()), llama_batch_ext_free);
    if (!batch) return false;
    for (llama_pos i = 0; i < count; ++i) {
        const int idx = llama_batch_ext_add_token(batch.get(), 0, tokens[i]);
        if (idx < 0 || !llama_batch_ext_set_pos(batch.get(), idx, &i)) return false;
    }
    if (!llama_batch_ext_set_output_logits(batch.get(), count - 1, true) ||
        llama_process(ctx.get(), LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0 || Stop::check(&task)) return false;
    const float * logits = llama_get_logits_ith(ctx.get(), -1);
    if (!logits) return false;
    for (size_t i = 0; i < classes; ++i) {
        scores[i] = logits[ids[i]];
        if (!std::isfinite(scores[i])) return false;
    }
    return true;
}
}

#if defined(__ANDROID__) && !defined(DUCKY_EVAL_CLI)
extern "C" JNIEXPORT void JNICALL
Java_com_ashcastle_duckyslicer_LocalClassifier_stop(JNIEnv *, jobject, jlong id) {
    stopped.store(id, std::memory_order_relaxed);
}

extern "C" JNIEXPORT jfloatArray JNICALL
Java_com_ashcastle_duckyslicer_LocalClassifier_classify(
        JNIEnv * env, jobject, jstring path, jstring adapter_path, jbyteArray input, jlong id) {
    if (!path || !adapter_path || !input || !id) return nullptr;
    const jsize size = env->GetArrayLength(input);
    if (size < 1 || size > 4096) return nullptr;
    Stop task{id, Clock::now() + std::chrono::seconds(40)};
    try {
        std::string prompt(size, '\0');
        env->GetByteArrayRegion(input, 0, size, reinterpret_cast<jbyte *>(prompt.data()));
        if (env->ExceptionCheck()) return nullptr;
        const char * p = env->GetStringUTFChars(path, nullptr);
        if (!p) return nullptr;
        const auto free_path = [env, path](const char * value) { env->ReleaseStringUTFChars(path, value); };
        std::unique_ptr<const char, decltype(free_path)> held(p, free_path);
        auto model = open_model(p);
        if (!model || Stop::check(&task)) return nullptr;
        const char * q = env->GetStringUTFChars(adapter_path, nullptr);
        if (!q) return nullptr;
        const auto free_q = [env, adapter_path](const char * value) {
            env->ReleaseStringUTFChars(adapter_path, value);
        };
        std::unique_ptr<const char, decltype(free_q)> held_q(q, free_q);
        // Never run the short prompt against an untuned base if installation failed.
        Adapter lora(llama_adapter_lora_init(model.get(), q), llama_adapter_lora_free);
        Scores scores{};
        if (!lora || !evaluate(model.get(), lora.get(), prompt, task, scores)) return nullptr;
        jfloatArray result = env->NewFloatArray(jsize(classes));
        if (result) env->SetFloatArrayRegion(result, 0, jsize(classes), scores.data());
        return result;
    } catch (...) {
        return nullptr;
    }
}
#else
// Evaluation reuses the weights but creates an empty context for each line.
int main(int argc, char ** argv) {
    if (argc != 3 && argc != 4) return 2;
    std::ifstream file(argv[2]);
    std::string pattern((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
    while (!pattern.empty() && (pattern.back() == '\n' || pattern.back() == '\r')) pattern.pop_back();
    const std::string slot = "{{symptom}}";
    const auto pos = pattern.find(slot);
    if (pos == std::string::npos) return 2;
    auto model = open_model(argv[1]);
    if (!model) return 3;
    Adapter lora(nullptr, llama_adapter_lora_free);
    if (argc == 4) {
        lora.reset(llama_adapter_lora_init(model.get(), argv[3]));
        if (!lora) return 5;
    }
    std::string line;
    while (std::getline(std::cin, line)) {
        auto prompt = pattern;
        prompt.replace(pos, slot.size(), line);
        Stop task{1, Clock::now() + std::chrono::seconds(40)};
        Scores scores{};
        if (!evaluate(model.get(), lora.get(), prompt, task, scores)) return 4;
        for (float score : scores) std::cout << score << ' ';
        std::cout << std::endl;
    }
}
#endif
