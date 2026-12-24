#include "android_pthread_compat.h"

#include <aaudio/AAudio.h>
#include <math.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

#define RATE 44100
#define CHANNELS 2
#define DURATION_SECONDS 2
#define FREQ_HZ 440.0

int main(void) {
  AAudioStreamBuilder *builder;
  if (AAudio_createStreamBuilder(&builder) != AAUDIO_OK) {
    printf("FAIL: createStreamBuilder\n");
    return 1;
  }
  AAudioStreamBuilder_setDirection(builder, AAUDIO_DIRECTION_OUTPUT);
  AAudioStreamBuilder_setSampleRate(builder, RATE);
  AAudioStreamBuilder_setChannelCount(builder, CHANNELS);
  AAudioStreamBuilder_setFormat(builder, AAUDIO_FORMAT_PCM_I16);
  AAudioStreamBuilder_setPerformanceMode(builder, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
  AAudioStreamBuilder_setSharingMode(builder, AAUDIO_SHARING_MODE_SHARED);

  AAudioStream *stream;
  aaudio_result_t result = AAudioStreamBuilder_openStream(builder, &stream);
  AAudioStreamBuilder_delete(builder);
  if (result != AAUDIO_OK) {
    printf("FAIL: openStream: %s\n", AAudio_convertResultToText(result));
    return 1;
  }

  printf("opened: rate=%d channels=%d format=%d burst=%d capacity=%d\n",
         AAudioStream_getSampleRate(stream), AAudioStream_getChannelCount(stream),
         AAudioStream_getFormat(stream), AAudioStream_getFramesPerBurst(stream),
         AAudioStream_getBufferCapacityInFrames(stream));

  if (AAudioStream_requestStart(stream) != AAUDIO_OK) {
    printf("FAIL: requestStart\n");
    return 1;
  }

  // Moderate volume (about 1/4 full scale) quiet A440 tone, not full-scale.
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
      int16_t sample = (int16_t)(sin(phase) * 8000.0); // ~1/4 full scale
      buf[i * CHANNELS] = sample;
      buf[i * CHANNELS + 1] = sample;
      phase += phase_inc;
      if (phase > 2.0 * M_PI)
        phase -= 2.0 * M_PI;
    }
    aaudio_result_t written = AAudioStream_write(stream, buf, this_chunk, 500000000);
    if (written < 0) {
      printf("FAIL: write error %s\n", AAudio_convertResultToText(written));
      return 1;
    }
    frames_done += written;
  }

  int64_t frame_position = 0, time_nanos = 0;
  aaudio_result_t ts_result =
      AAudioStream_getTimestamp(stream, CLOCK_MONOTONIC, &frame_position, &time_nanos);
  int64_t frames_written = AAudioStream_getFramesWritten(stream);
  int32_t xruns = AAudioStream_getXRunCount(stream);

  printf("frames_written=%lld frame_position=%lld (ts result=%d) xruns=%d\n",
         (long long)frames_written, (long long)frame_position, ts_result, xruns);

  AAudioStream_requestStop(stream);
  AAudioStream_close(stream);

  if (xruns == 0)
    printf("PASS (no underruns)\n");
  else
    printf("PASS with %d underruns\n", xruns);
  return 0;
}
