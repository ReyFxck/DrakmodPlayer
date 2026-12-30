#pragma once
#include <jni.h>
#include <cstdint>
#include <vector>

std::vector<int16_t> openmpt_previewPcm(int fd, int frames);
std::vector<int16_t> xmp_previewPcm(int fd, int frames);

// libxmp

jboolean xmp_init(JNIEnv* env, jint rate, jint ms, jint mode, jint channels, jint api, jint flags);
jboolean xmp_setSequence(JNIEnv* env, jint seq);
jboolean xmp_testFd(JNIEnv* env, jint fd, jobject modInfo);
jint xmp_deinit(JNIEnv* env);
jint xmp_endPlayer(JNIEnv* env);
jint xmp_getPatternRows(JNIEnv* env, jint pat);
jint xmp_getPlayer(JNIEnv* env, jint parm);
jint xmp_loadFd(JNIEnv* env, jint fd, jobject modInfo);
jint xmp_mute(JNIEnv* env, jint chn, jint status);
jint xmp_channelMix(jint channel, jint volume);
jint xmp_releaseModule(JNIEnv* env);
jint xmp_seek(JNIEnv* env, jint time, jboolean precise);
jint xmp_setPlayer(JNIEnv* env, jint parm, jint value);
jboolean xmp_setPlaybackSpeed(float speed);
jint xmp_startPlayer(JNIEnv* env, jint rate, jint format);
jobjectArray xmp_getFormats(JNIEnv* env);
void xmp_getChannelData(JNIEnv* env, jobject channelInfo);
void xmp_getFrameInfo(JNIEnv* env, jobject frameInfo);
void xmp_getModVars(JNIEnv* env, jobject modVars);
void xmp_getPatternRow(JNIEnv* env, jint pat, jint row, jbyteArray notes, jbyteArray instruments, jbyteArray fxType, jbyteArray fxParm, jbyteArray fx2Type, jbyteArray fx2Parm);
void xmp_getSampleData(JNIEnv* env, jint chn, jint width, jbyteArray buffer);
void xmp_setLoopMode(JNIEnv* env, jboolean loop);
void xmp_setPlaying(JNIEnv* env, jboolean value);
void xmp_freeContext(JNIEnv* env);

// libopenmpt

jboolean openmpt_renderWavFd(jint inputFd, jint outputFd, jint soloChannel);
jboolean openmpt_init(JNIEnv* env, jint rate, jint ms, jint mode, jint channels, jint api, jint flags);
jboolean openmpt_setSequence(JNIEnv* env, jint seq);
jboolean openmpt_setPlaybackFactors(float tempo, float pitch);
jboolean openmpt_testFd(JNIEnv* env, jint fd, jobject modInfo);
jint openmpt_deinit(JNIEnv* env);
jint openmpt_endPlayer(JNIEnv* env);
jint openmpt_getPatternRows(JNIEnv* env, jint pat);
jint openmpt_getPlayer(JNIEnv* env, jint parm);
jint openmpt_loadFd(JNIEnv* env, jint fd, jobject modInfo);
jint openmpt_mute(JNIEnv* env, jint chn, jint status);
jint openmpt_channelMix(jint channel, jint volume, jint pan);
jboolean openmpt_patchModCells(JNIEnv* env, jintArray cells, jint channels);
jint openmpt_releaseModule(JNIEnv* env);
jint openmpt_seek(JNIEnv* env, jint time, jboolean precise);
jint openmpt_setPlayer(JNIEnv* env, jint parm, jint value);
jint openmpt_setResampler(JNIEnv* env, jint mode);
jint openmpt_startPlayer(JNIEnv* env, jint rate, jint format);
jobjectArray openmpt_getFormats(JNIEnv* env);
void openmpt_getChannelData(JNIEnv* env, jobject channelInfo);
void openmpt_getFrameInfo(JNIEnv* env, jobject frameInfo);
void openmpt_getModVars(JNIEnv* env, jobject modVars);
void openmpt_getPatternRow(JNIEnv* env, jint pat, jint row, jbyteArray notes, jbyteArray instruments, jbyteArray fxType, jbyteArray fxParm, jbyteArray fx2Type, jbyteArray fx2Parm);
void openmpt_getSampleData(JNIEnv* env, jint chn, jint width, jbyteArray buffer);
void openmpt_setLoopMode(JNIEnv* env, jboolean loop);
void openmpt_setPlaying(JNIEnv* env, jboolean value);
void openmpt_freeContext(JNIEnv* env);

std::vector<int16_t> legacy_previewPcm(int fd, int frames);
// Legacy replay (HivelyTracker and Doom MUS)

jboolean legacy_init(JNIEnv* env, jint rate, jint ms, jint mode, jint channels, jint api, jint flags);
jboolean legacy_setSequence(JNIEnv* env, jint seq);
jboolean legacy_testFd(JNIEnv* env, jint fd, jobject modInfo);
jint legacy_deinit(JNIEnv* env);
jint legacy_endPlayer(JNIEnv* env);
jint legacy_getPatternRows(JNIEnv* env, jint pat);
jint legacy_getPlayer(JNIEnv* env, jint parm);
jint legacy_loadFd(JNIEnv* env, jint fd, jobject modInfo);
jint legacy_mute(JNIEnv* env, jint chn, jint status);
jint legacy_channelMix(jint channel, jint volume, jint pan);
jint legacy_releaseModule(JNIEnv* env);
jint legacy_seek(JNIEnv* env, jint time, jboolean precise);
jint legacy_setPlayer(JNIEnv* env, jint parm, jint value);
jint legacy_startPlayer(JNIEnv* env, jint rate, jint format);
jobjectArray legacy_getFormats(JNIEnv* env);
void legacy_getChannelData(JNIEnv* env, jobject channelInfo);
void legacy_getFrameInfo(JNIEnv* env, jobject frameInfo);
void legacy_getModVars(JNIEnv* env, jobject modVars);
void legacy_getPatternRow(JNIEnv* env, jint pat, jint row, jbyteArray notes, jbyteArray instruments, jbyteArray fxType, jbyteArray fxParm, jbyteArray fx2Type, jbyteArray fx2Parm);
void legacy_getSampleData(JNIEnv* env, jint chn, jint width, jbyteArray buffer);
void legacy_setLoopMode(JNIEnv* env, jboolean loop);
void legacy_setPlaying(JNIEnv* env, jboolean value);
void legacy_freeContext(JNIEnv* env);
