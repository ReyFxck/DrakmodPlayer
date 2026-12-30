#include "player-common.h"
#include "player.h"
#include "legacy-replay.h"
#include <algorithm>
#include <memory>
#include <mutex>

namespace {
std::mutex mutex;
std::unique_ptr<legacy::Song> song;
DelayLine<legacy::Frame, SNAPSHOT_SLOTS> snapshots;
int rate = 44100, sequence = 0, loops = 0, since = 0;
std::atomic<bool> repeat(false);
std::atomic<int> globalVolume(100);
std::atomic<int> totalMs(0), channelCount(0), rows(0), loopCount(0);
std::array<bool, legacy::CHANNELS> muted{};
std::array<int, legacy::CHANNELS> mix{}, pan{};
void applyChannels() {
  if (!song) return;
  for (int i = 0; i < song->info.channels; ++i) {
    song->setMix(i, mix[i], pan[i]); song->mute(i, muted[i]);
  }
}
int render(void* output, int32_t frames, int32_t channels, int32_t bytes) {
  if (!song || channels < 1 || channels > 2 || (bytes != 2 && bytes != 4)) return -1;
  std::array<int16_t, 512 * 2> stereo{};
  int done = 0;
  const int gain = globalVolume.load(std::memory_order_relaxed);
  while (done < frames) {
    const int chunk = std::min<int>(512, frames - done);
    int n = song->render(stereo.data(), chunk);
    if (n == 0 && repeat.load(std::memory_order_relaxed)) {
      song->reset(sequence);
      ++loops;
      loopCount.store(loops, std::memory_order_relaxed);
      n = song->render(stereo.data(), chunk);
    }
    if (!n) break;
    for (int i = 0; i < n; ++i) {
      for (int ch = 0; ch < channels; ++ch) {
        const int value = channels == 1 ? (int(stereo[i * 2]) + stereo[i * 2 + 1]) / 2 : stereo[i * 2 + ch];
        const int scaled = value * gain / 100;
        const int index = (done + i) * channels + ch;
        if (bytes == 4) static_cast<int32_t*>(output)[index] = scaled * 65536;
        else static_cast<int16_t*>(output)[index] = static_cast<int16_t>(scaled);
      }
    }
    done += n;
  }
  if (done < frames) std::memset(static_cast<char*>(output) + done * channels * bytes, 0, (frames - done) * channels * bytes);
  since += frames;
  if (since >= rate / SNAPSHOT_HZ) {
    since = 0;
    snapshots.push(audio_render_frame() + frames, [&](legacy::Frame& out) { out = song->snapshot(); });
  }
  return done ? 0 : -1;
}
void resetSnapshots() {
  snapshots.reset(); since = rate; loopCount = 0; loops = 0;
}
void drop() {
  song.reset(); totalMs = 0; channelCount = 0; rows = 0; sequence = 0;
  resetSnapshots(); clear_module_ended();
}
std::string title(const std::string& value) { return decodeModuleText(value.c_str(), ModuleCharset::LATIN1); }
bool setSequence(int seq) {
  if (!song || !song->reset(seq)) return false;
  sequence = seq; applyChannels(); resetSnapshots();
  totalMs = song->info.sequences[seq].second; clear_module_ended(); return true;
}
} // namespace

jboolean legacy_init(JNIEnv*, jint requested, jint ms, jint mode, jint channels, jint api, jint flags) {
  const int actual = open_audio(requested, ms, mode, channels, api, flags);
  if (actual < 0) return JNI_FALSE;
  rate = actual;
  set_render_callback(render);
  return JNI_TRUE;
}
jboolean legacy_testFd(JNIEnv* env, jint fd, jobject modInfo) {
  UniqueFd owned(fd); auto data = readFd(fd);
  legacy::Info info;
  if (!legacy::probe(data.data(), data.size(), info)) return JNI_FALSE;
  return setModInfo(env, modInfo, title(info.title), info.type) ? JNI_TRUE : JNI_FALSE;
}
jint legacy_loadFd(JNIEnv* env, jint fd, jobject modInfo) {
  UniqueFd owned(fd);
  auto data = readFd(fd);
  auto loaded = legacy::open(data.data(), data.size(), rate);
  if (!loaded) return -1;
  if (!setModInfo(env, modInfo, title(loaded->info.title), loaded->info.type)) return -1;
  RenderPause pause; pause.stay_stopped();
  std::lock_guard<std::mutex> lock(mutex);
  drop(); song = std::move(loaded);
  muted.fill(false); mix.fill(100); pan.fill(-1);
  channelCount = song->info.channels; rows = song->info.rows;
  setSequence(0); return 0;
}
jint legacy_startPlayer(JNIEnv*, jint, jint) {
  RenderPause pause; pause.stay_stopped();
  std::lock_guard<std::mutex> lock(mutex);
  if (!song) return -1;
  set_render_callback(render);
  applyChannels();
  clear_module_ended();
  set_playing(1);
  return 0;
}
jint legacy_endPlayer(JNIEnv*) { set_playing(0); return 0; }
jint legacy_releaseModule(JNIEnv*) {
  RenderPause pause; pause.stay_stopped();
  std::lock_guard<std::mutex> lock(mutex);
  drop(); return 0;
}
jint legacy_deinit(JNIEnv* env) {
  legacy_releaseModule(env); set_render_callback(nullptr); close_audio(); return 0;
}
void legacy_freeContext(JNIEnv* env) { legacy_releaseModule(env); }
void legacy_setPlaying(JNIEnv*, jboolean value) { set_playing(value); }
void legacy_setLoopMode(JNIEnv*, jboolean value) { repeat = value; }
jboolean legacy_setSequence(JNIEnv*, jint seq) {
  RenderPause pause;
  std::lock_guard<std::mutex> lock(mutex);
  return setSequence(seq) ? JNI_TRUE : JNI_FALSE;
}
jint legacy_seek(JNIEnv*, jint ms, jboolean) {
  RenderPause pause; std::lock_guard<std::mutex> lock(mutex);
  if (!song) return -1;
  const int position = song->seek(ms);
  applyChannels(); resetSnapshots(); clear_module_ended(); return position;
}
jint legacy_mute(JNIEnv*, jint ch, jint status) {
  RenderPause pause; std::lock_guard<std::mutex> lock(mutex);
  if (!song || ch < 0 || ch >= song->info.channels) return -1;
  if (status >= 0) { muted[ch] = status != 0; song->mute(ch, muted[ch]); }
  return muted[ch] ? 1 : 0;
}
jint legacy_channelMix(jint ch, jint volume, jint p) {
  RenderPause pause; std::lock_guard<std::mutex> lock(mutex);
  if (!song || ch < 0 || ch >= song->info.channels) return -1;
  if (volume >= 0) mix[ch] = std::clamp<int>(volume, 0, 64) * 100 / 64;
  if (p >= 0) pan[ch] = std::clamp<int>(p, 0, 255);
  if (volume >= 0 || p >= 0) song->setMix(ch, mix[ch], pan[ch]);
  return (((mix[ch] * 64 + 50) / 100) << 9) | pan[ch];
}
jint legacy_setPlayer(JNIEnv*, jint parm, jint value) {
  if (parm == 7) globalVolume = std::clamp<int>(value, 0, 100);
  return 0;
}
jint legacy_getPlayer(JNIEnv*, jint parm) { return parm == 7 ? globalVolume.load() : 0; }
jobjectArray legacy_getFormats(JNIEnv* env) { return toStringArray(env, {"AHX", "HVL", "MUS (Doom)"}); }
jint legacy_getPatternRows(JNIEnv*, jint pat) {
  std::lock_guard<std::mutex> lock(mutex);
  return song && pat >= 0 && pat < song->info.positions ? song->info.rows : 0;
}
void legacy_getModVars(JNIEnv* env, jobject vars) {
  ModVarsData d;
  {
    std::lock_guard<std::mutex> lock(mutex);
    if (!song) return;
    const auto& i = song->info;
    d.name = title(i.title); d.type = i.type;
    d.engine = i.type.find("Doom") == 0 ? "MUS synth" : "HivelyTracker replay";
    d.chn = i.channels; d.pat = i.positions; d.trk = i.tracks;
    d.len = i.positions; d.rst = i.restart; d.gvl = 64;
    d.spd = i.rows ? 6 : 0; d.bpm = i.rows ? 125 : 0;
    d.ins = static_cast<int>(i.instruments.size()); d.smp = 0;
    d.sequences = i.sequences; d.numSequences = d.sequences.size();
    for (int j = 0; j < d.ins; ++j) d.instruments.push_back(indexedName(j + 1, title(i.instruments[j])));
  }
  publishModVars(env, vars, d);
}
void legacy_getFrameInfo(JNIEnv* env, jobject obj) {
  legacy::Frame f;
  if (!snapshots.read(audio_presented_frame(), f)) return;
  env->SetIntField(obj, g_frameInfo.pos, f.pos);
  env->SetIntField(obj, g_frameInfo.pattern, f.pos);
  env->SetIntField(obj, g_frameInfo.row, f.row);
  env->SetIntField(obj, g_frameInfo.numRows, rows);
  env->SetIntField(obj, g_frameInfo.frame, 0);
  env->SetIntField(obj, g_frameInfo.speed, f.speed);
  env->SetIntField(obj, g_frameInfo.bpm, f.bpm);
  env->SetIntField(obj, g_frameInfo.time, f.time);
  env->SetIntField(obj, g_frameInfo.totalTime, totalMs);
  env->SetIntField(obj, g_frameInfo.loopCount, loopCount);
  env->SetIntField(obj, g_frameInfo.volume, globalVolume);
  env->SetIntField(obj, g_frameInfo.virtChannels, channelCount);
  env->SetIntField(obj, g_frameInfo.virtUsed, channelCount);
  env->SetIntField(obj, g_frameInfo.sequence, f.sequence);
}
void legacy_getChannelData(JNIEnv* env, jobject obj) {
  legacy::Frame f; ChannelData d;
  if (snapshots.read(audio_presented_frame(), f)) {
    d.count = channelCount.load();
    for (int ch = 0; ch < d.count && ch < legacy::CHANNELS; ++ch) {
      const auto& c = f.channels[ch];
      d.notes[ch] = c.note; d.keys[ch] = c.note;
      d.instruments[ch] = d.samples[ch] = c.instrument; d.volumes[ch] = d.finalVols[ch] = c.volume;
      d.pans[ch] = c.pan; d.periods[ch] = c.period;
    }
  }
  publishChannelData(env, obj, d);
}
void legacy_getPatternRow(JNIEnv* env, jint pat, jint row, jbyteArray notes, jbyteArray ins,
    jbyteArray fx, jbyteArray param, jbyteArray fx2, jbyteArray param2) {
  if (!notes || !ins || !fx || !param || !fx2 || !param2) return;
  PatternRow d;
  {
    std::lock_guard<std::mutex> lock(mutex);
    if (!song || pat < 0 || pat >= song->info.positions || row < 0 || row >= song->info.rows) return;
    d.count = song->info.channels;
    for (int ch = 0; ch < d.count; ++ch) {
      const auto c = song->cell(pat, row, ch);
      d.notes[ch] = c.note; d.instruments[ch] = c.instrument;
      d.fxType[ch] = c.fx || c.param ? c.fx : -1; d.fxParam[ch] = c.param;
      d.fx2Type[ch] = c.fx2 || c.param2 ? c.fx2 : -1; d.fx2Param[ch] = c.param2;
    }
  }
  publishPatternRow(env, d, notes, ins, fx, param, fx2, param2);
}
void legacy_getSampleData(JNIEnv* env, jint ch, jint width, jbyteArray buffer) {
  if (!buffer || width <= 0) return;
  width = std::min<int>({width, MAX_BUFFER_SIZE, env->GetArrayLength(buffer)});
  std::array<jbyte, MAX_BUFFER_SIZE> bytes{};
  legacy::Frame f;
  if (ch >= 0 && ch < channelCount && ch < legacy::CHANNELS && snapshots.read(audio_presented_frame(), f)) {
    for (int i = 0; i < width; ++i) bytes[i] = f.channels[ch].wave[i % legacy::WAVE];
  }
  env->SetByteArrayRegion(buffer, 0, width, bytes.data());
}
std::vector<int16_t> legacy_previewPcm(int fd, int frames) {
  UniqueFd owned(fd); auto data = readFd(fd);
  auto preview = legacy::open(data.data(), data.size(), 44100);
  if (!preview || frames <= 0) return {};
  std::vector<int16_t> result(static_cast<size_t>(frames) * 2);
  const int count = preview->render(result.data(), frames);
  result.resize(static_cast<size_t>(count) * 2);
  return result;
}
