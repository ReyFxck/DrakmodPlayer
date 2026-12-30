//
// Created by Lossy on 6/10/2026.
//
#include <exception>
#include <memory>
#include <type_traits>
#include "player-common.h"
#include "player.h"
#include "audio.h"
#include "flac-export.h"

constexpr const char* TAG = "Drakplayer JNI";

#define METHOD(type, name) JNIEXPORT type JNICALL Java_com_lossydragon_renderer_Player_##name

#define BACKEND_OPENMPT 0
#define BACKEND_LIBXMP 1
#define BACKEND_LEGACY 2
#define BACKEND_INVALID -1

static std::atomic<int> g_backend(BACKEND_INVALID);

static bool isOpenMpt() {
  return g_backend == BACKEND_OPENMPT;
}

static bool checkBackend(JNIEnv* env, const char* method) {
  if (g_backend != BACKEND_INVALID) return true;
  LOG_ERROR("%s() - invalid backend", method);
  jclass cls = env->FindClass("java/lang/IllegalStateException");
  if (cls) env->ThrowNew(cls, "no backend selected");
  return false;
}

static void throwBadBackend(JNIEnv* env) {
  jclass cls = env->FindClass("java/lang/IllegalArgumentException");
  if (cls) env->ThrowNew(cls, "unknown backend id");
}

// A C++ exception (std::bad_alloc on a huge file, say) must never unwind into the VM: that
// aborts the process. Every entry point runs through here, which logs it and reports failure.
template <typename R, typename F>
static R guarded(const char* method, R fallback, F&& body) {
  try {
    return body();
  } catch (const std::exception& e) {
    LOG_ERROR("%s() - native exception: %s", method, e.what());
  } catch (...) {
    LOG_ERROR("%s() - unknown native exception", method);
  }
  return fallback;
}

template <typename F>
static void guarded(const char* method, F&& body) {
  guarded(method, 0, [&]() {
    body();
    return 0;
  });
}

// Keeps a parameter out of template deduction, so literals convert to the backend's own types.
template <typename T>
using Plain = std::common_type_t<T>;

// Runs the selected backend's function; `fallback` (with a Java exception pending) when none is selected.
template <typename R, typename... A>
static R dispatch(JNIEnv* env, const char* method, Plain<R> fallback, R (*mpt)(JNIEnv*, A...), R (*xmp)(JNIEnv*, A...), R (*legacy)(JNIEnv*, A...), Plain<A>... args) {
  return guarded(method, fallback, [&]() -> R {
    if (!checkBackend(env, method)) return fallback;
    return (isOpenMpt() ? mpt : g_backend == BACKEND_LEGACY ? legacy : xmp)(env, args...);
  });
}

template <typename... A>
static void dispatch(JNIEnv* env, const char* method, void (*mpt)(JNIEnv*, A...), void (*xmp)(JNIEnv*, A...), void (*legacy)(JNIEnv*, A...), Plain<A>... args) {
  guarded(method, [&]() {
    if (checkBackend(env, method)) (isOpenMpt() ? mpt : g_backend == BACKEND_LEGACY ? legacy : xmp)(env, args...);
  });
}

extern "C" {

// Runs on the thread that loads the library, before any native method can be called.
JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
  JNIEnv* env = nullptr;
  if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
  if (!initFieldIds(env)) {
    LOG_ERROR("JNI_OnLoad() - a model class or field is missing");
    return JNI_ERR;
  }
  return JNI_VERSION_1_6;
}

METHOD(void, setBackend)(JNIEnv* env, jobject, jint backend) {
  if (backend != BACKEND_OPENMPT && backend != BACKEND_LIBXMP && backend != BACKEND_LEGACY) {
    throwBadBackend(env);
    return;
  }
  LOG_INFO("setBackend() - switching to %s", backend == BACKEND_OPENMPT ? "openmpt" : backend == BACKEND_LEGACY ? "legacy" : "libxmp");
  g_backend = backend;
}

METHOD(void, deinitInactive)(JNIEnv* env, jobject) {
  guarded("deinitInactive", [&]() {
    if (!checkBackend(env, "deinitInactive")) return;
    if (g_backend != BACKEND_LIBXMP) xmp_freeContext(env);
    if (g_backend != BACKEND_OPENMPT) openmpt_freeContext(env);
    if (g_backend != BACKEND_LEGACY) legacy_freeContext(env);
  });
}

METHOD(jboolean, init)(JNIEnv* env, jobject, jint rate, jint ms, jint mode, jint channels, jint api, jint flags) {
  return dispatch(env, "init", JNI_FALSE, openmpt_init, xmp_init, legacy_init, rate, ms, mode, channels, api, flags);
}

METHOD(jint, deinit)(JNIEnv* env, jobject) {
  return dispatch(env, "deinit", -1, openmpt_deinit, xmp_deinit, legacy_deinit);
}

METHOD(jint, loadModuleFd)(JNIEnv* env, jobject, jint fd, jobject modInfo) {
  return guarded("loadModuleFd", -1, [&]() -> jint {
    if (!checkBackend(env, "loadModuleFd")) {
      close(fd); // ownership was transferred by ParcelFileDescriptor.detachFd()
      return -1;
    }
    if (g_backend == BACKEND_LEGACY) return legacy_loadFd(env, fd, modInfo);
    return isOpenMpt() ? openmpt_loadFd(env, fd, modInfo) : xmp_loadFd(env, fd, modInfo);
  });
}

METHOD(jboolean, testModuleFd)(JNIEnv* env, jobject, jint fd, jobject modInfo) {
  // Either is safe to call regardless of chosen backend.
  return guarded("testModuleFd", JNI_FALSE, [&]() -> jboolean {
    if (g_backend == BACKEND_LEGACY) return legacy_testFd(env, fd, modInfo);
    return isOpenMpt() ? openmpt_testFd(env, fd, modInfo) : xmp_testFd(env, fd, modInfo);
  });
}

// Probe a specified decoder without changing g_backend or interrupting the audio stream.
METHOD(jboolean, testModuleFdForBackend)(JNIEnv* env, jobject, jint fd, jobject modInfo, jint backend) {
  return guarded("testModuleFdForBackend", JNI_FALSE, [&]() -> jboolean {
    if (backend == BACKEND_OPENMPT) return openmpt_testFd(env, fd, modInfo);
    if (backend == BACKEND_LIBXMP) return xmp_testFd(env, fd, modInfo);
    if (backend == BACKEND_LEGACY) return legacy_testFd(env, fd, modInfo);
    close(fd);
    return JNI_FALSE;
  });
}

METHOD(jboolean, setPlaybackFactors)(JNIEnv*, jobject, jfloat tempo, jfloat pitch) {
  return guarded("setPlaybackFactors", JNI_FALSE, [&]() -> jboolean {
    if (isOpenMpt()) return openmpt_setPlaybackFactors(tempo, pitch);
    if (g_backend == BACKEND_LIBXMP && pitch == 1.0f) return xmp_setPlaybackSpeed(tempo);
    return JNI_FALSE;
  });
}

METHOD(jint, getAudioEq)(JNIEnv*, jobject) {
  return static_cast<jint>(get_audio_eq());
}

METHOD(void, setAudioEq)(JNIEnv*, jobject, jint low, jint mid, jint high, jint echo) {
  set_audio_eq(low, mid, high, echo);
}

METHOD(jint, getParametricEq)(JNIEnv*, jobject, jint band) {
  return static_cast<jint>(get_parametric_eq(band));
}

METHOD(void, setParametricEq)(JNIEnv*, jobject, jint band, jint freq, jint gain, jint qTenths) {
  set_parametric_eq(band, freq, gain, qTenths);
}

METHOD(void, fadeOutForTransition)(JNIEnv*, jobject) {
  fade_out_for_transition();
}

METHOD(jboolean, prepareCrossfade)(JNIEnv*, jobject, jint milliseconds) {
  return guarded("prepareCrossfade", JNI_FALSE, [&]() -> jboolean {
    return prepare_crossfade(milliseconds) ? JNI_TRUE : JNI_FALSE;
  });
}

METHOD(void, clearCrossfade)(JNIEnv*, jobject) {
  clear_crossfade();
}

METHOD(jshortArray, renderPreviewPcmFd)(JNIEnv* env, jobject, jint fd, jint backend, jint seconds) {
  return guarded("renderPreviewPcmFd", static_cast<jshortArray>(nullptr), [&]() -> jshortArray {
    if (seconds < 1 || seconds > 20 || (backend != BACKEND_OPENMPT && backend != BACKEND_LIBXMP && backend != BACKEND_LEGACY)) {
      UniqueFd invalid(fd);
      return nullptr;
    }
    auto pcm = backend == BACKEND_OPENMPT
        ? openmpt_previewPcm(fd, seconds * 44100)
        : backend == BACKEND_LEGACY ? legacy_previewPcm(fd, seconds * 44100) : xmp_previewPcm(fd, seconds * 44100);
    if (pcm.empty()) return nullptr;
    auto output = env->NewShortArray(static_cast<jsize>(pcm.size()));
    if (output) env->SetShortArrayRegion(output, 0, static_cast<jsize>(pcm.size()), pcm.data());
    return output;
  });
}

METHOD(jboolean, renderWavFd)(JNIEnv*, jobject, jint inputFd, jint outputFd, jint soloChannel) {
  return guarded("renderWavFd", JNI_FALSE, [&]() -> jboolean {
    return openmpt_renderWavFd(inputFd, outputFd, soloChannel);
  });
}

METHOD(jboolean, encodeFlacFd)(JNIEnv*, jobject, jint wavFd, jint flacFd) {
  UniqueFd input(wavFd), output(flacFd);
  return guarded("encodeFlacFd", JNI_FALSE, [&]() -> jboolean {
    std::unique_ptr<FILE, decltype(&fclose)> wav(fdopen(input.fd, "rb"), fclose);
    if (!wav) return JNI_FALSE;
    input.fd = -1;
    std::unique_ptr<FILE, decltype(&fclose)> flac(fdopen(output.fd, "wb"), fclose);
    if (!flac) return JNI_FALSE;
    output.fd = -1;
    return drakflac::encode(wav.get(), flac.get()) ? JNI_TRUE : JNI_FALSE;
  });
}

METHOD(jint, startPlayer)(JNIEnv* env, jobject, jint rate, jint format) {
  return dispatch(env, "startPlayer", -1, openmpt_startPlayer, xmp_startPlayer, legacy_startPlayer, rate, format);
}

METHOD(jint, endPlayer)(JNIEnv* env, jobject) {
  return dispatch(env, "endPlayer", -1, openmpt_endPlayer, xmp_endPlayer, legacy_endPlayer);
}

METHOD(jint, playAudio)(JNIEnv* env, jobject) {
  return checkBackend(env, "playAudio") ? restart_audio() : -1;
}

METHOD(jint, releaseModule)(JNIEnv* env, jobject) {
  return dispatch(env, "releaseModule", -1, openmpt_releaseModule, xmp_releaseModule, legacy_releaseModule);
}

METHOD(jboolean, hasAudioDisconnected)(JNIEnv*, jobject) {
  return has_audio_disconnected() ? JNI_TRUE : JNI_FALSE;
}

METHOD(jboolean, hasModuleEnded)(JNIEnv* env, jobject) {
  return checkBackend(env, "hasModuleEnded") && has_module_ended() ? JNI_TRUE : JNI_FALSE;
}

METHOD(void, setPlaying)(JNIEnv* env, jobject, jboolean value) {
  dispatch(env, "setPlaying", openmpt_setPlaying, xmp_setPlaying, legacy_setPlaying, value);
}

METHOD(void, setLoopMode)(JNIEnv* env, jobject, jboolean loop) {
  dispatch(env, "setLoopMode", openmpt_setLoopMode, xmp_setLoopMode, legacy_setLoopMode, loop);
}

METHOD(jint, seek)(JNIEnv* env, jobject, jint time, jboolean precise) {
  return dispatch(env, "seek", -1, openmpt_seek, xmp_seek, legacy_seek, time, precise);
}

METHOD(jint, mute)(JNIEnv* env, jobject, jint chn, jint status) {
  return dispatch(env, "mute", -1, openmpt_mute, xmp_mute, legacy_mute, chn, status);
}

METHOD(jboolean, patchModCells)(JNIEnv* env, jobject, jintArray cells, jint channels) {
  return guarded("patchModCells", JNI_FALSE, [&]() -> jboolean {
    return isOpenMpt() && cells ? openmpt_patchModCells(env, cells, channels) : JNI_FALSE;
  });
}

METHOD(jint, channelMix)(JNIEnv*, jobject, jint channel, jint volume, jint pan) {
  return guarded("channelMix", -1, [&]() -> jint {
    if (g_backend == BACKEND_INVALID) return -1;
    if (isOpenMpt()) return openmpt_channelMix(channel, volume, pan);
    if (g_backend == BACKEND_LEGACY) return legacy_channelMix(channel, volume, pan);
    return pan == -1 ? xmp_channelMix(channel, volume) : -1;
  });
}

METHOD(void, getFrameInfo)(JNIEnv* env, jobject, jobject frameInfo) {
  dispatch(env, "getFrameInfo", openmpt_getFrameInfo, xmp_getFrameInfo, legacy_getFrameInfo, frameInfo);
}

METHOD(jint, setPlayer)(JNIEnv* env, jobject, jint parm, jint value) {
  return dispatch(env, "setPlayer", -1, openmpt_setPlayer, xmp_setPlayer, legacy_setPlayer, parm, value);
}

METHOD(jint, getPlayer)(JNIEnv* env, jobject, jint parm) {
  return dispatch(env, "getPlayer", 0, openmpt_getPlayer, xmp_getPlayer, legacy_getPlayer, parm);
}

METHOD(void, getModVars)(JNIEnv* env, jobject, jobject modVars) {
  dispatch(env, "getModVars", openmpt_getModVars, xmp_getModVars, legacy_getModVars, modVars);
}

// Both format lists are static library data, so this works for either backend at any time,
// independent of (and without touching) the one currently selected.
METHOD(jobjectArray, getFormats)(JNIEnv* env, jobject, jint backend) {
  return guarded("getFormats", static_cast<jobjectArray>(nullptr), [&]() -> jobjectArray {
    if (backend != BACKEND_OPENMPT && backend != BACKEND_LIBXMP && backend != BACKEND_LEGACY) {
      throwBadBackend(env);
      return nullptr;
    }
    return backend == BACKEND_OPENMPT ? openmpt_getFormats(env) : backend == BACKEND_LEGACY ? legacy_getFormats(env) : xmp_getFormats(env);
  });
}

METHOD(void, getChannelData)(JNIEnv* env, jobject, jobject channelInfo) {
  dispatch(env, "getChannelData", openmpt_getChannelData, xmp_getChannelData, legacy_getChannelData, channelInfo);
}

METHOD(jint, getPatternRows)(JNIEnv* env, jobject, jint pat) {
  return dispatch(env, "getPatternRows", 0, openmpt_getPatternRows, xmp_getPatternRows, legacy_getPatternRows, pat);
}

METHOD(void, getPatternRow)(JNIEnv* env, jobject, jint pat, jint row, jbyteArray rowNotes, jbyteArray rowInstruments, jbyteArray rowFxType, jbyteArray rowFxParm, jbyteArray rowFx2Type, jbyteArray rowFx2Parm) {
  dispatch(env, "getPatternRow", openmpt_getPatternRow, xmp_getPatternRow, legacy_getPatternRow, pat, row, rowNotes, rowInstruments, rowFxType, rowFxParm, rowFx2Type, rowFx2Parm);
}

METHOD(void, getSampleData)(JNIEnv* env, jobject, jint chn, jint width, jbyteArray buffer) {
  dispatch(env, "getSampleData", openmpt_getSampleData, xmp_getSampleData, legacy_getSampleData, chn, width, buffer);
}

METHOD(jboolean, setSequence)(JNIEnv* env, jobject, jint seq) {
  return dispatch(env, "setSequence", JNI_FALSE, openmpt_setSequence, xmp_setSequence, legacy_setSequence, seq);
}

METHOD(void, setSpectrumCapture)(JNIEnv*, jobject, jboolean enabled) {
  set_spectrum_capture(enabled == JNI_TRUE);
}

METHOD(jint, readSpectrumPcm)(JNIEnv* env, jobject, jshortArray output) {
  if (!output) return 0;
  const jsize count = env->GetArrayLength(output);
  if (count <= 0 || count > 8192) return 0;
  int16_t pcm[8192]{};
  const int rate = read_spectrum_pcm(pcm, count);
  if (rate > 0) env->SetShortArrayRegion(output, 0, count, pcm);
  return rate;
}

METHOD(jint, readSpectrumStereo)(JNIEnv* env, jobject, jshortArray output) {
  if (!output) return 0;
  const jsize count = env->GetArrayLength(output);
  if (count <= 0 || count > 16384 || (count & 1)) return 0;
  int16_t pcm[16384]{};
  const int rate = read_spectrum_stereo(pcm, count / 2);
  if (rate > 0) env->SetShortArrayRegion(output, 0, count, pcm);
  return rate;
}

METHOD(void, getAudioStats)(JNIEnv* env, jobject, jobject info) {
  guarded("getAudioStats", [&]() {
    if (checkBackend(env, "getAudioStats")) publishAudioStats(env, info);
  });
}

METHOD(jint, setResampler)(JNIEnv* env, jobject, jint mode) {
  return guarded("setResampler", 0, [&]() -> jint {
    if (!checkBackend(env, "setResampler")) return 0;
    if (!isOpenMpt()) {
      LOG_WARN("setResampler() - libxmp backend does not support resampler");
      return 0;
    }
    return openmpt_setResampler(env, mode);
  });
}
}
