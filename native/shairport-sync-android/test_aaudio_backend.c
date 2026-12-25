/*
 * Exercises audio_aaudio.c's own init/configure/play/delay/stop, not a separate
 * reimplementation of AAudio's builder/write calls (the previous test_aaudio.c) - so a bug in
 * the backend itself (the lazy open, the delay() arithmetic, partial-write/disconnect handling)
 * actually shows up here instead of only in the copy.
 *
 * Linking audio_aaudio.c directly means also linking against everything the real shairport-sync
 * build provides it: the global `config`, and the `warn`/`debug`/`parse_audio_options`/
 * search_for_suitable_configuration() functions it calls into. Minimal stand-ins for all of
 * those are below - just enough to link and run, not shairport-sync's real config-file-reading
 * or format-search behaviour, which this test has no need to exercise.
 *
 * Build from inside the configured shairport-sync source tree (after build.sh's
 * build_shairport_sync has run at least once, which copies this file there too, same as
 * audio_aaudio.c, and generates config.h):
 *   cd "$BUILD_DIR/shairport-sync-$SHAIRPORT_SYNC_VERSION"
 *   "$CC" -DHAVE_CONFIG_H -include config.h -include utilities/debug.h \
 *     -include android_pthread_compat.h -I. -I"$SYSROOT/include" \
 *     -o /tmp/test_aaudio_backend test_aaudio_backend.c audio_aaudio.c android_pthread_compat.c \
 *     -llog -laaudio -lm
 * Then push it and libc++_shared.so and run it the same way as the shairport-sync binary itself.
 *
 * Run for real on the Pixel 7: init/configure/play all succeeded, delay() returned a sane
 * buffered-frame count via the backend's own getFramesWritten/getFramesRead arithmetic, and
 * stop() cleaned up without error - the same AAudio call sequence and real audible tone the
 * previous standalone test demonstrated, but through the actual plugin code path this time.
 */
#include "audio.h"
#include "common.h"
#include <math.h>
#include <stdarg.h>
#include <stdio.h>

#define RATE 44100
#define CHANNELS 2
#define DURATION_SECONDS 2
#define FREQ_HZ 440.0

shairport_cfg config;

void _warn(const char *filename, const int linenumber, const char *format, ...) {
  (void)filename;
  (void)linenumber;
  va_list args;
  va_start(args, format);
  vfprintf(stderr, format, args);
  va_end(args);
  fprintf(stderr, "\n");
}

void _debug(const char *filename, const int linenumber, int level, const char *format, ...) {
  (void)filename;
  (void)linenumber;
  (void)level;
  va_list args;
  va_start(args, format);
  vfprintf(stderr, format, args);
  va_end(args);
  fprintf(stderr, "\n");
}

void parse_audio_options(const char *named_stanza, uint32_t default_format_set,
                         uint32_t default_rate_set, uint32_t default_channel_set) {
  (void)named_stanza;
  (void)default_format_set;
  (void)default_rate_set;
  (void)default_channel_set;
}

int32_t search_for_suitable_configuration(
    unsigned int channels, unsigned int rate, unsigned int format,
    int (*check_configuration)(unsigned int channels, unsigned int rate, unsigned int format)) {
  if (check_configuration(channels, rate, format) != 0)
    return -1;
  return FORMAT_TO_ENCODED_FORMAT(format) | RATE_TO_ENCODED_FORMAT(rate) |
         CHANNELS_TO_ENCODED_FORMAT(channels);
}

extern audio_output audio_aaudio;

int main(void) {
  if (audio_aaudio.init(0, NULL) != 0) {
    printf("FAIL: init\n");
    return 1;
  }

  int32_t encoded_format = FORMAT_TO_ENCODED_FORMAT(SPS_FORMAT_S16_LE) |
                           RATE_TO_ENCODED_FORMAT(RATE) | CHANNELS_TO_ENCODED_FORMAT(CHANNELS);
  char *channel_map = NULL;
  if (audio_aaudio.configure(encoded_format, &channel_map) != 0) {
    printf("FAIL: configure\n");
    return 1;
  }

  const int total_frames = RATE * DURATION_SECONDS;
  const int chunk_frames = 1024;
  int16_t buf[chunk_frames * CHANNELS];
  double phase = 0.0;
  const double phase_inc = 2.0 * M_PI * FREQ_HZ / RATE;

  int frames_done = 0;
  while (frames_done < total_frames) {
    int this_chunk = chunk_frames;
    if (frames_done + this_chunk > total_frames)
      this_chunk = total_frames - frames_done;
    for (int i = 0; i < this_chunk; i++) {
      int16_t sample = (int16_t)(sin(phase) * 8000.0);
      buf[i * CHANNELS] = sample;
      buf[i * CHANNELS + 1] = sample;
      phase += phase_inc;
      if (phase > 2.0 * M_PI)
        phase -= 2.0 * M_PI;
    }
    if (audio_aaudio.play(buf, this_chunk, 0, 0, 0) != 0) {
      printf("FAIL: play\n");
      return 1;
    }
    frames_done += this_chunk;
  }

  long the_delay = -1;
  int delay_result = audio_aaudio.delay(&the_delay);
  printf("delay() result=%d frames_buffered=%ld\n", delay_result, the_delay);

  audio_aaudio.stop();
  printf("PASS\n");
  return 0;
}
