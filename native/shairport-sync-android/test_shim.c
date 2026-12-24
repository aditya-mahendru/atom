#include "android_pthread_compat.h"

#include <stdatomic.h>
#include <stdio.h>
#include <time.h>

static atomic_int cleanup_ran = 0;
static atomic_int ticks = 0;

static void cleanup_handler(void *arg) {
  (void)arg;
  atomic_store(&cleanup_ran, 1);
  printf("worker: cleanup handler ran\n");
  fflush(stdout);
}

static void *worker(void *arg) {
  (void)arg;
  pthread_cleanup_push(cleanup_handler, NULL);
  for (;;) {
    struct timespec ts = {.tv_sec = 2, .tv_nsec = 0};
    nanosleep(&ts, NULL); /* the "blocking call" a cancel signal must interrupt */
    pthread_testcancel();
    atomic_fetch_add(&ticks, 1);
    printf("worker: tick %d\n", atomic_load(&ticks));
    fflush(stdout);
  }
  pthread_cleanup_pop(1);
  return NULL;
}

static pthread_mutex_t cond_mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t cond = PTHREAD_COND_INITIALIZER;
static atomic_int cond_cleanup_ran = 0;

static void cond_cleanup_handler(void *arg) {
  pthread_mutex_t *m = (pthread_mutex_t *)arg;
  pthread_mutex_unlock(m);
  atomic_store(&cond_cleanup_ran, 1);
  printf("cond_worker: cleanup handler ran\n");
  fflush(stdout);
}

static atomic_int predicate_true = 0;

/* Nothing ever sets predicate_true or signals `cond` - this thread should
 * only ever leave via cancellation while blocked in pthread_cond_wait,
 * exactly like shairport-sync's activity_monitor_thread_code waiting on an
 * event that will never come during shutdown. The while/testcancel shape
 * (not a bare single pthread_cond_wait call) is the textbook-correct,
 * standards-required usage - pthread_cond_wait can always return
 * spuriously, with or without cancellation - and matches how shairport-sync
 * itself calls it (activity_monitor.c). */
static void *cond_worker(void *arg) {
  (void)arg;
  pthread_mutex_lock(&cond_mutex);
  pthread_cleanup_push(cond_cleanup_handler, &cond_mutex);
  while (!atomic_load(&predicate_true)) {
    pthread_cond_wait(&cond, &cond_mutex);
    pthread_testcancel();
  }
  pthread_cleanup_pop(1);
  return NULL;
}

int main(void) {
  pthread_t t;
  struct timespec t0, t1;

  if (pthread_create(&t, NULL, worker, NULL) != 0) {
    printf("FAIL: pthread_create failed\n");
    return 1;
  }

  struct timespec req = {.tv_sec = 0, .tv_nsec = 300 * 1000 * 1000};
  nanosleep(&req, NULL);

  clock_gettime(CLOCK_MONOTONIC, &t0);
  if (pthread_cancel(t) != 0) {
    printf("FAIL: pthread_cancel failed\n");
    return 1;
  }

  void *retval = NULL;
  if (pthread_join(t, &retval) != 0) {
    printf("FAIL: pthread_join failed\n");
    return 1;
  }
  clock_gettime(CLOCK_MONOTONIC, &t1);

  double elapsed_ms = (t1.tv_sec - t0.tv_sec) * 1000.0 + (t1.tv_nsec - t0.tv_nsec) / 1e6;

  printf("joined after %.1f ms, retval=%s, cleanup_ran=%d, ticks=%d\n", elapsed_ms,
         retval == PTHREAD_CANCELED ? "PTHREAD_CANCELED" : "other", atomic_load(&cleanup_ran),
         atomic_load(&ticks));

  int ok = 1;
  if (retval != PTHREAD_CANCELED) {
    printf("FAIL: expected PTHREAD_CANCELED\n");
    ok = 0;
  }
  if (!atomic_load(&cleanup_ran)) {
    printf("FAIL: cleanup handler did not run\n");
    ok = 0;
  }
  if (elapsed_ms > 500.0) {
    printf("FAIL: join took too long (%.1f ms) - signal did not interrupt nanosleep promptly\n",
           elapsed_ms);
    ok = 0;
  }
  if (atomic_load(&ticks) != 0) {
    printf("FAIL: worker completed an extra tick after cancellation was requested\n");
    ok = 0;
  }

  /* Second case: a thread blocked in pthread_cond_wait with nothing ever
   * signalling it - the case Bionic's real pthread_cond_wait doesn't
   * surface a cancel signal to on its own. */
  pthread_t ct;
  if (pthread_create(&ct, NULL, cond_worker, NULL) != 0) {
    printf("FAIL: pthread_create (cond_worker) failed\n");
    return 1;
  }
  nanosleep(&req, NULL); /* give it time to reach pthread_cond_wait */

  clock_gettime(CLOCK_MONOTONIC, &t0);
  if (pthread_cancel(ct) != 0) {
    printf("FAIL: pthread_cancel (cond_worker) failed\n");
    return 1;
  }
  void *cond_retval = NULL;
  if (pthread_join(ct, &cond_retval) != 0) {
    printf("FAIL: pthread_join (cond_worker) failed\n");
    return 1;
  }
  clock_gettime(CLOCK_MONOTONIC, &t1);
  double cond_elapsed_ms = (t1.tv_sec - t0.tv_sec) * 1000.0 + (t1.tv_nsec - t0.tv_nsec) / 1e6;

  printf("cond_worker joined after %.1f ms, retval=%s, cond_cleanup_ran=%d\n", cond_elapsed_ms,
         cond_retval == PTHREAD_CANCELED ? "PTHREAD_CANCELED" : "other",
         atomic_load(&cond_cleanup_ran));

  if (cond_retval != PTHREAD_CANCELED) {
    printf("FAIL: cond_worker expected PTHREAD_CANCELED\n");
    ok = 0;
  }
  if (!atomic_load(&cond_cleanup_ran)) {
    printf("FAIL: cond_worker cleanup handler did not run\n");
    ok = 0;
  }
  if (cond_elapsed_ms > 500.0) {
    printf("FAIL: cond_worker join took too long (%.1f ms) - cancellation did not break it out of "
           "pthread_cond_wait promptly\n",
           cond_elapsed_ms);
    ok = 0;
  }

  printf(ok ? "PASS\n" : "OVERALL FAIL\n");
  return ok ? 0 : 1;
}
