/*
 * AAudio output driver for shairport-sync on Android (story #25, criterion 2).
 * Written for this project - not copied from any other Android port.
 *
 * Modelled on shairport-sync's own audio_ao.c (its simplest "real" backend) for
 * the overall init/get_configuration/configure/play/stop shape, adapted to
 * AAudio's stream-builder API. AAudio itself only guarantees 16-bit PCM at this
 * project's minSdk (26) - 24/32-bit formats need API 31 - so only S16 is
 * offered here.
 */

#include "audio.h"
#include "common.h"
#include <aaudio/AAudio.h>
#include <errno.h>
#include <time.h>

typedef struct {
  sps_format_t sps_format;
  aaudio_format_t aaudio_format;
} sps_aaudio_t;

static sps_aaudio_t format_lookup[] = {
    {SPS_FORMAT_S16_LE, AAUDIO_FORMAT_PCM_I16},
};

static sps_aaudio_t *sps_format_lookup(sps_format_t to_find) {
  unsigned int i;
  for (i = 0; i < sizeof(format_lookup) / sizeof(sps_aaudio_t); i++)
    if (format_lookup[i].sps_format == to_find)
      return &format_lookup[i];
  return NULL;
}

static AAudioStream *stream = NULL;
static int32_t current_encoded_output_format = 0;
static int32_t rate_configured = 0;
static int32_t channels_configured = 0;
static aaudio_format_t format_configured = AAUDIO_FORMAT_PCM_I16;

static int build_and_open_stream(AAudioStream **out_stream, int32_t rate, int32_t channels,
                                 aaudio_format_t format) {
  AAudioStreamBuilder *builder;
  if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK)
    return -1;
  AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
  AAudioStreamBuilder_setSampleRate(builder, rate);
  AAudioStreamBuilder_setChannelCount(builder, channels);
  AAudioStreamBuilder_setFormat(builder, format);
  AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
  AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);
  /* Capacity is fixed at open time - request generous headroom (~300ms) up front so
   * ensure_stream_open() has real room to widen the active buffer size into later. The HAL
   * clamps this to whatever it can actually support; this is just the ask. */
  AAudioStreamBuilder_setBufferCapacityInFrames(builder, rate * 3 / 10);
  aaudio_result_t result = AAudioStreamBuilder_openStream(builder, out_stream);
  AAudioStreamBuilder_delete(builder);
  return result == AAUDIO_OK ? 0 : -1;
}

static int check_configuration(unsigned int channels, unsigned int rate, unsigned int format) {
  sps_aaudio_t *info = sps_format_lookup((sps_format_t)format);
  if (info == NULL)
    return EINVAL;
  AAudioStream *probe = NULL;
  if (build_and_open_stream(&probe, (int32_t)rate, (int32_t)channels, info->aaudio_format) != 0)
    return EINVAL;
  AAudioStream_close(probe);
  return 0;
}

static int32_t get_configuration(unsigned int channels, unsigned int rate, unsigned int format) {
  return search_for_suitable_configuration(channels, rate, format, &check_configuration);
}

static int configure(int32_t requested_encoded_format, char **channel_map) {
  sps_aaudio_t *info =
      sps_format_lookup((sps_format_t)FORMAT_FROM_ENCODED_FORMAT(requested_encoded_format));
  if (info == NULL)
    return EINVAL;
  current_encoded_output_format = requested_encoded_format;
  rate_configured = RATE_FROM_ENCODED_FORMAT(requested_encoded_format);
  channels_configured = CHANNELS_FROM_ENCODED_FORMAT(requested_encoded_format);
  format_configured = info->aaudio_format;
  if (channel_map != NULL)
    *channel_map = NULL; // no channel map support yet
  return 0;
}

static int ensure_stream_open(void) {
  if (stream != NULL)
    return 0;
  if (build_and_open_stream(&stream, rate_configured, channels_configured, format_configured) != 0) {
    warn("aaudio: could not open an output stream for %d/%d.", rate_configured,
         channels_configured);
    return -1;
  }
  /* This process has no real-time scheduling priority (confirmed: shairport-sync's
   * own "Can not set realtime properties of thread" warning), so AAUDIO_PERFORMANCE_MODE_LOW_LATENCY's
   * default, minimal buffer underruns under ordinary scheduling jitter - observed directly via
   * AAudioStream_getXRunCount() climbing steadily during real playback. Widen the buffer to the
   * stream's full capacity: still low-latency (the mode itself is unchanged), just far more
   * tolerant of a delayed write, and shairport-sync's own sync algorithm already compensates for
   * whatever extra latency this adds via this backend's delay() callback. */
  int32_t capacity = AAudioStream_getBufferCapacityInFrames(stream);
  if (capacity > 0)
    AAudioStream_setBufferSizeInFrames(stream, capacity);
  if (AAudioStream_requestStart(stream) != AAUDIO_OK) {
    AAudioStream_close(stream);
    stream = NULL;
    return -1;
  }
  return 0;
}

static int play(void *buf, int samples, __attribute__((unused)) int sample_type,
                __attribute__((unused)) uint32_t timestamp,
                __attribute__((unused)) uint64_t playtime) {
  if (ensure_stream_open() != 0)
    return -1;

  // format_configured is always AAUDIO_FORMAT_PCM_I16 (see format_lookup above), so buf is
  // always int16_t frames of channels_configured samples each.
  int16_t *cursor = (int16_t *)buf;
  int remaining = samples;
  int reopened_once = 0;
  while (remaining > 0) {
    int old_state;
    pthread_setcancelstate(PTHREAD_CANCEL_DISABLE, &old_state); // don't let a cancel land mid-write
    aaudio_result_t written = AAudioStream_write(stream, cursor, remaining, 500000000 /* 500ms */);
    pthread_setcancelstate(old_state, NULL);

    if (written == AAUDIO_ERROR_DISCONNECTED && !reopened_once) {
      // A disconnected stream (output route change - A2DP/USB connect or disconnect,
      // the audio server restarting, ...) never recovers on its own; every later write
      // would return this same error forever otherwise. Android's own AAudio guidance
      // is to close it and open a fresh one - once per call, so a route that's stuck
      // disconnected still surfaces as a real error instead of retrying indefinitely.
      debug(1, "aaudio: stream disconnected, reopening.");
      AAudioStream_close(stream);
      stream = NULL;
      reopened_once = 1;
      if (ensure_stream_open() != 0)
        return -1;
      continue;
    }

    if (written < 0) {
      debug(1, "aaudio: write error %s.", AAudio_convertResultToText(written));
      return (int)written;
    }
    if (written == 0)
      break; // genuinely stalled (timed out); don't spin forever within this one call
    // Partial writes happen whenever the 500ms timeout expires on a slow/stalled stream;
    // short-circuiting here (as this used to) silently dropped the remainder with no log,
    // which plays back as an audible glitch - loop until the whole buffer is written instead.
    cursor += (int)written * channels_configured;
    remaining -= (int)written;
  }
  return 0;
}

static void stop(void) {
  if (stream != NULL) {
    AAudioStream_requestStop(stream);
    AAudioStream_close(stream);
    stream = NULL;
  }
}

static void flush(void) {
  if (stream != NULL)
    AAudioStream_requestFlush(stream);
}

// Reports how many frames are still buffered between the last frame handed to
// AAudio and the frame the hardware has actually consumed. getTimestamp() on this
// device/HAL keeps returning AAUDIO_ERROR_INVALID_STATE well past the brief
// post-requestStart() window AAudio's own docs describe (confirmed via a live test
// where it failed on every call through #40), so this uses getFramesRead() instead -
// AAudio's own docs say it "will be advanced by the endpoint" for an output stream,
// i.e. driven by real hardware progress, with no timestamp call involved at all. A
// wall-clock-based estimate was tried here first but created a feedback loop: whenever
// play() paused, the estimate kept climbing on its own and reported a shrinking,
// eventually-zero delay regardless of the real backlog, which fed player.c's own
// lead-in pacing logic a wrong, moving-target number and stalled it outright.
static int delay(long *the_delay) {
  if (stream == NULL)
    return -1;
  int64_t frames_written = AAudioStream_getFramesWritten(stream);
  int64_t frames_read = AAudioStream_getFramesRead(stream);
  int64_t buffered = frames_written - frames_read;
  if (buffered < 0)
    buffered = 0;
  *the_delay = (long)buffered;
  return 0;
}

static int init(__attribute__((unused)) int argc, __attribute__((unused)) char **argv) {
  /* Matches the ~300ms AAudio buffer capacity requested above, so shairport-sync's own
   * player thread keeps feeding this far ahead rather than only the 150ms a tighter setting
   * would ask for - more slack end-to-end for the non-realtime-scheduled process to absorb a
   * late write without the AAudio buffer actually running dry. */
  config.audio_backend_buffer_desired_length = 0.3;
  config.audio_backend_latency_offset = 0;
  parse_audio_options("aaudio", SPS_FORMAT_NON_FFMPEG_SET, SPS_RATE_NON_FFMPEG_SET,
                       SPS_CHANNNEL_NON_FFMPEG_SET);
  return 0;
}

static void deinit(void) { stop(); }

audio_output audio_aaudio = {.name = "aaudio",
                             .help = NULL,
                             .init = &init,
                             .deinit = &deinit,
                             .get_configuration = &get_configuration,
                             .configure = &configure,
                             .play = &play,
                             .stop = &stop,
                             .is_running = NULL,
                             .flush = &flush,
                             .delay = &delay,
                             .stats = NULL,
                             .volume = NULL,
                             .parameters = NULL,
                             .mute = NULL};
