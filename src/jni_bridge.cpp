// Sohel Ice Fishing - JNI bridge (Java <-> C++ core)
#include <jni.h>

#include <cstdint>

#include "ice_core.h"

namespace {

ice::Game* g_game = nullptr;

ice::Game& game() {
    if (g_game == nullptr) g_game = new ice::Game(1u);
    return *g_game;
}

void putLongs(JNIEnv* env, jlongArray arr, const jlong* v, int n) {
    env->SetLongArrayRegion(arr, 0, n, v);
}

void putInts(JNIEnv* env, jintArray arr, const jint* v, int n) {
    env->SetIntArrayRegion(arr, 0, n, v);
}

jlongArray spinToArray(JNIEnv* env, const ice::SpinResult& r, long long balance) {
    jlong v[7];
    v[0] = r.segment;
    v[1] = r.type;
    v[2] = r.totalBet;
    v[3] = r.won;
    v[4] = r.net;
    v[5] = r.badgeMultiplier;
    v[6] = balance;
    jlongArray out = env->NewLongArray(7);
    putLongs(env, out, v, 7);
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL Java_com_sohel_icefishing_MainActivity_nativeNew(JNIEnv*, jobject, jlong seed) {
    delete g_game;
    g_game = new ice::Game((uint32_t)seed);
}

JNIEXPORT void JNICALL Java_com_sohel_icefishing_MainActivity_nativeFree(JNIEnv*, jobject) {
    delete g_game;
    g_game = nullptr;
}

JNIEXPORT void JNICALL Java_com_sohel_icefishing_MainActivity_nativeReset(JNIEnv*, jobject) {
    game().reset();
}

JNIEXPORT jlong JNICALL Java_com_sohel_icefishing_MainActivity_nativeBalance(JNIEnv*, jobject) {
    return game().balance();
}

JNIEXPORT jlong JNICALL Java_com_sohel_icefishing_MainActivity_nativeTotalBet(JNIEnv*, jobject) {
    return game().totalBet();
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeBet(JNIEnv*, jobject, jint spot, jlong amount) {
    return game().placeBet(spot, amount) ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeUndo(JNIEnv*, jobject) {
    return game().undo() ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeCanUndo(JNIEnv*, jobject) {
    return game().canUndo() ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeCanDouble(JNIEnv*, jobject) {
    return game().canDouble() ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeDouble(JNIEnv*, jobject) {
    return game().doubleBets() ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeAllBonuses(JNIEnv*, jobject, jlong chip) {
    return game().allBonuses(chip) ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeCanRefill(JNIEnv*, jobject) {
    return game().canRefill() ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeRefill(JNIEnv*, jobject) {
    return game().refill() ? 1 : 0;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeAddWin(JNIEnv*, jobject, jlong amount) {
    return game().addBonusWin(amount) ? 1 : 0;
}

JNIEXPORT jlongArray JNICALL Java_com_sohel_icefishing_MainActivity_nativeBets(JNIEnv* env, jobject) {
    jlong v[ice::SPOT_COUNT];
    for (int i = 0; i < ice::SPOT_COUNT; ++i) v[i] = game().betAt(i);
    jlongArray out = env->NewLongArray(ice::SPOT_COUNT);
    putLongs(env, out, v, ice::SPOT_COUNT);
    return out;
}

JNIEXPORT jintArray JNICALL Java_com_sohel_icefishing_MainActivity_nativeWheel(JNIEnv* env, jobject) {
    const int* L = ice::wheelLayout();
    jint v[ice::WHEEL_SEGMENTS];
    for (int i = 0; i < ice::WHEEL_SEGMENTS; ++i) v[i] = L[i];
    jintArray out = env->NewIntArray(ice::WHEEL_SEGMENTS);
    putInts(env, out, v, ice::WHEEL_SEGMENTS);
    return out;
}

JNIEXPORT jintArray JNICALL Java_com_sohel_icefishing_MainActivity_nativeHistory(JNIEnv* env, jobject) {
    const std::vector<int>& h = game().history();
    int n = (int)h.size();
    jint v[ice::HISTORY_LEN];
    for (int i = 0; i < n && i < ice::HISTORY_LEN; ++i) v[i] = h[i];
    jintArray out = env->NewIntArray(n);
    if (n > 0) putInts(env, out, v, n);
    return out;
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeBadgeSegment(JNIEnv*, jobject) {
    return game().badgeSegment();
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeBadgeMultiplier(JNIEnv*, jobject) {
    return game().badgeMultiplier();
}

JNIEXPORT jlongArray JNICALL Java_com_sohel_icefishing_MainActivity_nativeSpin(JNIEnv* env, jobject) {
    ice::Game& g = game();
    ice::SpinResult r = g.spin();
    return spinToArray(env, r, g.balance());
}

JNIEXPORT jlongArray JNICALL Java_com_sohel_icefishing_MainActivity_nativeSpinAt(JNIEnv* env, jobject, jint seg) {
    ice::Game& g = game();
    ice::SpinResult r = g.spinAt(seg);
    return spinToArray(env, r, g.balance());
}

JNIEXPORT jstring JNICALL Java_com_sohel_icefishing_MainActivity_nativeSave(JNIEnv* env, jobject) {
    std::string s = game().save();
    return env->NewStringUTF(s.c_str());
}

JNIEXPORT jint JNICALL Java_com_sohel_icefishing_MainActivity_nativeLoad(JNIEnv* env, jobject, jstring text) {
    if (text == nullptr) return 0;
    const char* c = env->GetStringUTFChars(text, nullptr);
    if (c == nullptr) return 0;
    bool ok = game().load(std::string(c));
    env->ReleaseStringUTFChars(text, c);
    return ok ? 1 : 0;
}

}  // extern "C"
