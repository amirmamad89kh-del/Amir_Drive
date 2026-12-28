#include <jni.h>
#include <string>
#include <vector>
#include <mutex>
#include <algorithm>
#include <chrono>
#include "llama.h"

static llama_model *g_model = nullptr;
static std::mutex g_mutex;

extern "C" JNIEXPORT jboolean JNICALL
Java_com_example_a13assistant_AmirAiEngine_nativeLoadModel(
    JNIEnv *env, jobject, jstring jpath) {
    std::lock_guard<std::mutex> guard(g_mutex);
    if (g_model) return JNI_TRUE;

    const char *path = env->GetStringUTFChars(jpath, nullptr);
    if (!path) return JNI_FALSE;

    llama_backend_init();
    llama_model_params params = llama_model_default_params();
    params.n_gpu_layers = 0;
    g_model = llama_model_load_from_file(path, params);
    env->ReleaseStringUTFChars(jpath, path);
    return g_model ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_example_a13assistant_AmirAiEngine_nativeGenerate(
    JNIEnv *env, jobject, jstring jprompt, jint max_tokens) {
    std::lock_guard<std::mutex> guard(g_mutex);
    if (!g_model) return env->NewStringUTF("مدل هنوز بارگذاری نشده است.");

    const char *chars = env->GetStringUTFChars(jprompt, nullptr);
    if (!chars) return env->NewStringUTF("");
    std::string prompt(chars);
    env->ReleaseStringUTFChars(jprompt, chars);

    const llama_vocab *vocab = llama_model_get_vocab(g_model);
    int32_t needed = llama_tokenize(vocab, prompt.c_str(),
        (int32_t)prompt.size(), nullptr, 0, true, true);
    if (needed >= 0)
        return env->NewStringUTF("ساخت توکن‌های ورودی ممکن نشد.");

    std::vector<llama_token> tokens((size_t)(-needed));
    int32_t token_count = llama_tokenize(vocab, prompt.c_str(),
        (int32_t)prompt.size(), tokens.data(), (int32_t)tokens.size(), true, true);
    if (token_count <= 0)
        return env->NewStringUTF("متن ورودی قابل پردازش نبود.");
    tokens.resize((size_t)token_count);

    // Keep the most recent conversation turns within the phone-friendly context.
    const int32_t context_limit = 2048;
    const int32_t max_generation = std::max(32, std::min((int)max_tokens, 180));
    const int32_t prompt_limit = context_limit - max_generation - 8;
    if ((int32_t)tokens.size() > prompt_limit)
        tokens.erase(tokens.begin(), tokens.end() - prompt_limit);

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = context_limit;
    cp.n_batch = 512;
    llama_context *ctx = llama_init_from_model(g_model, cp);
    if (!ctx) return env->NewStringUTF("حافظه کافی برای پردازش مدل وجود ندارد.");
    llama_set_n_threads(ctx, 4, 4);

    llama_sampler *sampler = llama_sampler_chain_init(
        llama_sampler_chain_default_params());
    // Penalize repeated phrases/tokens, then use conservative sampling for stability.
    llama_sampler_chain_add(sampler,
        llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 96, 1.12f, 0.0f, 0.0f));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(30));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.86f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_min_p(0.05f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.58f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(
        (uint32_t)std::chrono::steady_clock::now().time_since_epoch().count()));

    std::string output;
    bool decoded = true;
    const int32_t batch_limit = std::max(1, (int)cp.n_batch);
    for (int32_t offset = 0; offset < (int32_t)tokens.size();) {
        const int32_t count = std::min(batch_limit, (int32_t)tokens.size() - offset);
        llama_batch batch = llama_batch_get_one(tokens.data() + offset, count);
        if (llama_decode(ctx, batch) != 0) { decoded = false; break; }
        offset += count;
    }

    if (decoded) {
        const int count = std::min((int)max_tokens, max_generation);
        for (int i = 0; i < count; ++i) {
            llama_token token = llama_sampler_sample(sampler, ctx, -1);
            if (llama_vocab_is_eog(vocab, token)) break;

            char piece[512];
            int32_t n = llama_token_to_piece(vocab, token, piece,
                (int32_t)sizeof(piece), 0, true);
            if (n > 0) output.append(piece, (size_t)n);
            else if (n < 0) {
                std::vector<char> large((size_t)(-n));
                n = llama_token_to_piece(vocab, token, large.data(),
                    (int32_t)large.size(), 0, true);
                if (n > 0) output.append(large.data(), (size_t)n);
            }

            llama_batch next = llama_batch_get_one(&token, 1);
            if (llama_decode(ctx, next) != 0) break;
        }
    } else {
        output = "پردازش متن ورودی ناموفق بود؛ پیام کوتاه‌تری بفرست.";
    }

    llama_sampler_free(sampler);
    llama_free(ctx);

    // Remove accidental whitespace-only output without altering Persian text.
    while (!output.empty() && (output.back() == ' ' || output.back() == '\n' || output.back() == '\r' || output.back() == '\t'))
        output.pop_back();
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_a13assistant_AmirAiEngine_nativeUnloadModel(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(g_mutex);
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    llama_backend_free();
}
