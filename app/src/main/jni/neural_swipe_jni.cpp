#include <jni.h>
#include <cstdint>
#include <cstring>
#include <vector>

#include "swipekb/swipe_layout.hpp"
#include "swipekb/swipe_net.hpp"

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_expressive_keyboard_NeuralSwipeNative_nativeLoad(JNIEnv *env, jclass, jbyteArray modelBytes) {
    if (!modelBytes) return 0L;
    jsize len = env->GetArrayLength(modelBytes);
    if (len <= 0) return 0L;
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(modelBytes, 0, len, reinterpret_cast<jbyte *>(buf.data()));
    auto *net = new swipekb::SwipeNet();
    if (!net->loadBytes(buf)) {
        delete net;
        return 0L;
    }
    return reinterpret_cast<jlong>(net);
}

JNIEXPORT jint JNICALL
Java_com_expressive_keyboard_NeuralSwipeNative_nativeSteps(JNIEnv *, jclass, jlong handle) {
    if (handle == 0L) return 0;
    auto *net = reinterpret_cast<swipekb::SwipeNet *>(handle);
    return net->steps();
}

JNIEXPORT void JNICALL
Java_com_expressive_keyboard_NeuralSwipeNative_nativeFree(JNIEnv *, jclass, jlong handle) {
    if (handle == 0L) return;
    delete reinterpret_cast<swipekb::SwipeNet *>(handle);
}

JNIEXPORT jfloatArray JNICALL
Java_com_expressive_keyboard_NeuralSwipeNative_nativeForward(
    JNIEnv *env, jclass,
    jlong handle,
    jfloatArray traceX,
    jfloatArray traceY,
    jdoubleArray traceT,
    jintArray keyLabels,
    jfloatArray keyCx,
    jfloatArray keyCy,
    jfloatArray keyHw,
    jfloatArray keyHh,
    jfloat aspect
) {
    if (handle == 0L || !traceX || !traceY || !traceT || !keyLabels || !keyCx || !keyCy || !keyHw || !keyHh) {
        return nullptr;
    }
    auto *net = reinterpret_cast<swipekb::SwipeNet *>(handle);
    if (!net->ready()) return nullptr;

    jsize nPts = env->GetArrayLength(traceX);
    jsize nKeys = env->GetArrayLength(keyLabels);
    if (nPts < 2 || nKeys < 2) return nullptr;
    if (env->GetArrayLength(traceY) < nPts || env->GetArrayLength(traceT) < nPts) {
        return nullptr;
    }
    if (env->GetArrayLength(keyCx) < nKeys || env->GetArrayLength(keyCy) < nKeys ||
        env->GetArrayLength(keyHw) < nKeys || env->GetArrayLength(keyHh) < nKeys) {
        return nullptr;
    }

    std::vector<float> tx(static_cast<size_t>(nPts));
    std::vector<float> ty(static_cast<size_t>(nPts));
    std::vector<double> tt(static_cast<size_t>(nPts));
    env->GetFloatArrayRegion(traceX, 0, nPts, tx.data());
    env->GetFloatArrayRegion(traceY, 0, nPts, ty.data());
    env->GetDoubleArrayRegion(traceT, 0, nPts, tt.data());

    std::vector<swipekb::SwipePoint> trace;
    trace.reserve(static_cast<size_t>(nPts));
    for (jsize i = 0; i < nPts; ++i) {
        trace.push_back(swipekb::SwipePoint{tx[i], ty[i], tt[i]});
    }

    std::vector<jint> kl(static_cast<size_t>(nKeys));
    std::vector<float> kcx(static_cast<size_t>(nKeys));
    std::vector<float> kcy(static_cast<size_t>(nKeys));
    std::vector<float> khw(static_cast<size_t>(nKeys));
    std::vector<float> khh(static_cast<size_t>(nKeys));
    env->GetIntArrayRegion(keyLabels, 0, nKeys, kl.data());
    env->GetFloatArrayRegion(keyCx, 0, nKeys, kcx.data());
    env->GetFloatArrayRegion(keyCy, 0, nKeys, kcy.data());
    env->GetFloatArrayRegion(keyHw, 0, nKeys, khw.data());
    env->GetFloatArrayRegion(keyHh, 0, nKeys, khh.data());

    std::vector<swipekb::SwipeKey> keys;
    keys.reserve(static_cast<size_t>(nKeys));
    for (jsize i = 0; i < nKeys; ++i) {
        keys.push_back(swipekb::SwipeKey{static_cast<char32_t>(kl[i]), kcx[i], kcy[i], khw[i], khh[i]});
    }
    swipekb::SwipeLayout layout(std::move(keys));

    swipekb::SwipeInput input;
    if (!net->buildInput(trace, layout, aspect, input)) return nullptr;

    std::vector<float> logProbs;
    if (!net->forward(input, logProbs)) return nullptr;

    jfloatArray out = env->NewFloatArray(static_cast<jsize>(logProbs.size()));
    if (!out) return nullptr;
    env->SetFloatArrayRegion(out, 0, static_cast<jsize>(logProbs.size()), logProbs.data());
    return out;
}

}
