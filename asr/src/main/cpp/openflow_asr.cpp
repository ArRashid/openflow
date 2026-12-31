//
// openflow_asr.cpp — JNI shim over libtinyasr.a (TinyASR vendored at third_party/tinyasr)
//
// Package com.openflow.asr — the Kotlin side owns the native handle and implements
// AutoCloseable. JNI outputs:
//   - UTF-8 JSON/text: jbyteArray (never NewStringUTF for transcripts — RULES N8)
//   - handles: jlong (0 = failure)
// Failing calls (load/session_new/push-failure) also fill the thread-local err
// buffer read back via shimLoadError()/shimSessionError().
//
#include <jni.h>
#include <cstring>
#include <string>
#include <vector>

#include "tinyasr.h"

// ---------- helpers ----------

static jbyteArray copyBytes(JNIEnv* env, const char* p, size_t n) {
    jbyteArray arr = env->NewByteArray((jsize) n);
    env->SetByteArrayRegion(arr, 0, (jsize) n, (const jbyte*) p);
    return arr;
}

static jbyteArray copyString(JNIEnv* env, const char* s) {
    if (s == nullptr) {
        return env->NewByteArray(0);
    }
    const size_t n = (size_t) strlen(s);
    return copyBytes(env, s, n);
}

static thread_local std::string sErr;
static void setErr(const char* reason) {
    sErr.assign(reason ? reason : "unknown error");
}
static void setErr(const std::string& reason) {
    sErr = reason;
}

// Read a jstring (or a jbyteArray) to a NUL-terminated C string.
// Returns the length of the NUL-terminated content (excluding NUL), or 0 on failure.
static size_t jstringToCString(JNIEnv* env, jstring jstr, char* buf, size_t cap) {
    const auto utfChars = env->GetStringUTFChars(jstr, nullptr);
    if (utfChars == nullptr) {
        buf[0] = '\0';
        return 0;
    }
    const auto len = strlen(utfChars);
    if (len >= cap) {
        const auto n = cap - 1;
        memcpy(buf, utfChars, n);
        buf[n] = '\0';
        env->ReleaseStringUTFChars(jstr, utfChars);
        return n;
    }
    memcpy(buf, utfChars, len);
    buf[len] = '\0';
    env->ReleaseStringUTFChars(jstr, utfChars);
    return len;
}

// jbyteArray (UTF-8) -> NUL-terminated C string
static std::string jbyteArrayToString(JNIEnv* env, jbyteArray jarr) {
    const auto len = (size_t) env->GetArrayLength(jarr);
    if (len == 0) return std::string();
    std::vector<jbyte> tmp(len);
    env->GetByteArrayRegion(jarr, 0, (jsize) len, tmp.data());
    return std::string((const char*) tmp.data(), len);
}

// ---------- JNI bridge (extern "C" — JNI requires the plain symbol name) ----------

extern "C" {

// static method. Models handle is a jlong (cast to void*); 0 on failure.
// Err text is read back with shimLoadError() after a failing call.
jlong Java_com_openflow_asr_TinyAsrNative_shimLoadFile(JNIEnv* env, jobject, jstring jasr, jstring jvad) {
    char asr[4096] = {0}, vad[4096] = {0};
    auto rlen = jstringToCString(env, jasr, asr, sizeof(asr));
    if (rlen == 0) { setErr("asr path is null or empty"); return 0; }
    if (rlen + 1 >= sizeof(asr)) { setErr("asr path too long"); return 0; }
    auto vlen = jstringToCString(env, jvad, vad, sizeof(vad));
    if (vlen == 0) { setErr("vad path is null or empty"); return 0; }
    if (vlen + 1 >= sizeof(vad)) { setErr("vad path too long"); return 0; }

    std::vector<char> errBuf(512);
    tinyasr_models* m = tinyasr_load_file(asr, vad, errBuf.data(), errBuf.size());
    if (m == nullptr) {
        setErr(errBuf.data());
        return 0;
    }
    return (jlong) (uintptr_t) m;
}

jbyteArray Java_com_openflow_asr_TinyAsrNative_shimLoadError(JNIEnv* env, jobject) {
    return copyString(env, sErr.c_str());
}

// ---------- versions ----------

jint Java_com_openflow_asr_TinyAsrNative_shimVersion(JNIEnv*, jobject) {
    return (jint) tinyasr_version();
}

// ---------- set_threads ----------

void Java_com_openflow_asr_TinyAsrNative_shimSetThreads(JNIEnv*, jobject, jlong models, jint threads) {
    if (models != 0) {
        tinyasr_set_threads((tinyasr_models*) (uintptr_t) models, (uint32_t) threads);
    }
}

// ---------- languages (string table) ----------

jint Java_com_openflow_asr_TinyAsrNative_shimLangCount(JNIEnv*, jobject, jlong models) {
    if (models == 0) return 0;
    return (jint) tinyasr_lang_count((const tinyasr_models*) (uintptr_t) models);
}

jbyteArray Java_com_openflow_asr_TinyAsrNative_shimLang(JNIEnv* env, jobject, jlong models, jint index) {
    if (models == 0) return env->NewByteArray(0);
    const char* s = tinyasr_lang((const tinyasr_models*) (uintptr_t) models, (uint32_t) index);
    return copyString(env, s);
}

// ---------- sessions ----------

// Returns a jlong handle (0 = failure: err via shimSessionError).
jlong Java_com_openflow_asr_TinyAsrNative_shimSessionNew(JNIEnv* env, jobject, jlong models, jbyteArray jlang) {
    if (models == 0) { setErr("models not loaded"); return 0; }
    const std::string lang = jbyteArrayToString(env, jlang);

    std::vector<char> errBuf(512);
    tinyasr_session* s = tinyasr_session_new(
        (const tinyasr_models*) (uintptr_t) models,
        lang.c_str(),
        nullptr,         // clock: NULL — re-decode time estimated (documented)
        0,               // beam: 0 = default
        0,               // low_cpu
        errBuf.data(),
        errBuf.size());
    if (s == nullptr) {
        setErr(errBuf.data());
        return 0;
    }
    return (jlong) (uintptr_t) s;
}

jbyteArray Java_com_openflow_asr_TinyAsrNative_shimSessionError(JNIEnv* env, jobject) {
    return copyString(env, sErr.c_str());
}

// Returns UTF-8 JSON of events (borrowed pointer copied into a fresh jbyteArray).
jbyteArray Java_com_openflow_asr_TinyAsrNative_shimSessionPush(JNIEnv* env, jobject, jlong session, jfloatArray pcm) {
    if (session == 0) return env->NewByteArray(0);
    const jsize n = env->GetArrayLength(pcm);
    std::vector<float> buf(n);
    env->GetFloatArrayRegion(pcm, 0, n, buf.data());
    const char* json = tinyasr_session_push((tinyasr_session*) (uintptr_t) session, buf.data(), buf.size());
    return copyString(env, json);
}

jbyteArray Java_com_openflow_asr_TinyAsrNative_shimSessionFinish(JNIEnv* env, jobject, jlong session) {
    if (session == 0) return env->NewByteArray(0);
    const char* json = tinyasr_session_finish((tinyasr_session*) (uintptr_t) session);
    return copyString(env, json);
}

jbyteArray Java_com_openflow_asr_TinyAsrNative_shimSessionLang(JNIEnv* env, jobject, jlong session) {
    if (session == 0) return env->NewByteArray(0);
    return copyString(env, tinyasr_session_lang((const tinyasr_session*) (uintptr_t) session));
}

void Java_com_openflow_asr_TinyAsrNative_shimSessionFree(JNIEnv*, jobject, jlong session) {
    if (session != 0) {
        tinyasr_session_free((tinyasr_session*) (uintptr_t) session);
    }
}

// ---------- models ----------

void Java_com_openflow_asr_TinyAsrNative_shimFree(JNIEnv*, jobject, jlong models) {
    if (models != 0) {
        tinyasr_free((tinyasr_models*) (uintptr_t) models);
    }
}
}
