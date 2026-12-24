#if defined(__ANDROID__)

#include "android_pthread_compat.h"
#undef pthread_create /* get the real symbol back for our own use below */
#undef recv
#undef usleep

#include <errno.h>
#include <poll.h>
#include <signal.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#define ATOM_CANCEL_SIGNAL (SIGRTMIN + 5)
#define ATOM_MAX_THREADS 64

typedef struct {
  pthread_t thread;
  atomic_int in_use;
  atomic_int ready; /* slot->thread holds the real created id, not a placeholder */
  atomic_int cancel_requested;
  atomic_int cancel_state;
  /* Bumped (under g_slots_mutex) every time the slot is freed. If the new thread finishes and
   * frees this slot before pthread_create() returns to its creator, another pthread_create()
   * can claim it for an unrelated, still-live thread before atom_slot_mark_ready() below runs -
   * comparing against the generation captured at allocation keeps that late write from
   * stamping the dead thread's id onto the live thread's slot. */
  unsigned int generation;
} atom_thread_slot_t;

static atom_thread_slot_t g_slots[ATOM_MAX_THREADS];
static pthread_mutex_t g_slots_mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_once_t g_signal_once = PTHREAD_ONCE_INIT;

/* NULL on a thread this compat layer didn't create (notably the process's
 * initial thread) - nobody cancels those here, so every function below
 * treats that as a harmless no-op rather than an error. */
static _Thread_local atom_thread_slot_t *g_self_slot;

static void atom_cancel_signal_handler(int sig) {
  (void)sig;
  /* Delivery alone is the point: it interrupts whatever blocking syscall the
   * target thread is in (EINTR, since sa_flags has no SA_RESTART below) so
   * it reaches its next pthread_testcancel() promptly. */
}

static void atom_install_signal_handler(void) {
  struct sigaction sa;
  memset(&sa, 0, sizeof(sa));
  sa.sa_handler = atom_cancel_signal_handler;
  sigemptyset(&sa.sa_mask);
  sa.sa_flags = 0;
  sigaction(ATOM_CANCEL_SIGNAL, &sa, NULL);
}

static atom_thread_slot_t *atom_alloc_slot(unsigned int *out_generation) {
  atom_thread_slot_t *found = NULL;
  pthread_mutex_lock(&g_slots_mutex);
  for (int i = 0; i < ATOM_MAX_THREADS; i++) {
    if (!atomic_load(&g_slots[i].in_use)) {
      found = &g_slots[i];
      /* ready is false until the real thread id is recorded below, under this
       * same mutex - atom_find_slot ignores a not-yet-ready slot entirely, so
       * there's no window where it could be mismatched against some other
       * thread (see the placeholder-write bug this replaced, below). */
      atomic_store(&found->ready, 0);
      atomic_store(&found->in_use, 1);
      *out_generation = found->generation; /* captured under the same lock a concurrent free bumps it under */
      break;
    }
  }
  pthread_mutex_unlock(&g_slots_mutex);
  return found;
}

static void atom_free_slot(atom_thread_slot_t *slot) {
  if (!slot)
    return;
  pthread_mutex_lock(&g_slots_mutex);
  slot->generation++;
  atomic_store(&slot->ready, 0);
  atomic_store(&slot->in_use, 0);
  pthread_mutex_unlock(&g_slots_mutex);
}

/* Records the real thread id once pthread_create has actually returned it,
 * making the slot matchable by atom_find_slot for the first time. Writing
 * slot->thread under the same mutex atom_find_slot reads it under (rather
 * than as a bare store) avoids a torn/stale read on platforms where pthread_t
 * isn't naturally atomic. Skipped if the generation no longer matches: the
 * thread this slot was allocated for already exited and freed it (possible
 * since the trampoline can run and finish before pthread_create() returns
 * here), and a second, unrelated pthread_create() has since claimed the same
 * slot - writing into it now would stamp a dead id onto a live thread. */
static void atom_slot_mark_ready(atom_thread_slot_t *slot, unsigned int generation, pthread_t thread) {
  pthread_mutex_lock(&g_slots_mutex);
  if (slot->generation == generation) {
    slot->thread = thread;
    atomic_store(&slot->ready, 1);
  }
  pthread_mutex_unlock(&g_slots_mutex);
}

static atom_thread_slot_t *atom_find_slot(pthread_t thread) {
  atom_thread_slot_t *found = NULL;
  pthread_mutex_lock(&g_slots_mutex);
  for (int i = 0; i < ATOM_MAX_THREADS; i++) {
    if (atomic_load(&g_slots[i].in_use) && atomic_load(&g_slots[i].ready) &&
        pthread_equal(g_slots[i].thread, thread)) {
      found = &g_slots[i];
      break;
    }
  }
  pthread_mutex_unlock(&g_slots_mutex);
  return found;
}

typedef struct {
  void *(*start_routine)(void *);
  void *arg;
  atom_thread_slot_t *slot;
} atom_trampoline_arg_t;

static void atom_trampoline_cleanup(void *arg) {
  atom_thread_slot_t *slot = (atom_thread_slot_t *)arg;
  g_self_slot = NULL;
  atom_free_slot(slot);
}

static void *atom_thread_trampoline(void *raw) {
  atom_trampoline_arg_t *targ = (atom_trampoline_arg_t *)raw;
  atom_thread_slot_t *slot = targ->slot;
  void *(*start_routine)(void *) = targ->start_routine;
  void *arg = targ->arg;
  free(targ);

  g_self_slot = slot;
  atomic_store(&slot->cancel_requested, 0);
  atomic_store(&slot->cancel_state, PTHREAD_CANCEL_ENABLE);
  /* A new thread inherits the creator's signal mask, which may have
   * ATOM_CANCEL_SIGNAL blocked (if the creator itself is currently inside a
   * cancellation-disabled section) - unblock it here to match the ENABLE
   * state just set above, so a pending cancel can actually interrupt this
   * thread's own blocking calls rather than sitting blocked indefinitely. */
  sigset_t unblock;
  sigemptyset(&unblock);
  sigaddset(&unblock, ATOM_CANCEL_SIGNAL);
  pthread_sigmask(SIG_UNBLOCK, &unblock, NULL);

  void *result;
  pthread_cleanup_push(atom_trampoline_cleanup, slot);
  result = start_routine(arg);
  pthread_cleanup_pop(1);
  return result;
}

int atom_pthread_create_compat(pthread_t *thread, const pthread_attr_t *attr,
                                void *(*start_routine)(void *), void *arg) {
  pthread_once(&g_signal_once, atom_install_signal_handler);

  unsigned int generation;
  atom_thread_slot_t *slot = atom_alloc_slot(&generation);
  if (!slot)
    return EAGAIN;

  atom_trampoline_arg_t *targ = malloc(sizeof(*targ));
  if (!targ) {
    atom_free_slot(slot);
    return ENOMEM;
  }
  targ->start_routine = start_routine;
  targ->arg = arg;
  targ->slot = slot;

  int rc = pthread_create(thread, attr, atom_thread_trampoline, targ);
  if (rc != 0) {
    free(targ);
    atom_free_slot(slot);
    return rc;
  }
  atom_slot_mark_ready(slot, generation, *thread);
  return 0;
}

int pthread_cancel(pthread_t thread) {
  atom_thread_slot_t *slot = atom_find_slot(thread);
  if (!slot)
    return ESRCH;
  atomic_store(&slot->cancel_requested, 1);
  pthread_kill(thread, ATOM_CANCEL_SIGNAL);
  return 0;
}

int pthread_setcancelstate(int state, int *oldstate) {
  if (!g_self_slot) {
    if (oldstate)
      *oldstate = PTHREAD_CANCEL_ENABLE;
    return 0;
  }
  int old = atomic_exchange(&g_self_slot->cancel_state, state);
  if (oldstate)
    *oldstate = old;

  /* cancel_state alone only gates pthread_testcancel(); it does nothing about a
   * cancel signal that's already in flight or arrives mid-syscall - delivery
   * interrupts a blocking call (EINTR) regardless of this flag, no matter when
   * it's checked. Mask the signal at the OS level instead while "disabled", so
   * pthread_cancel()'s pthread_kill() below just leaves it pending rather than
   * delivering it - a blocked signal never interrupts a syscall. Unmasking a
   * pending one on re-enable lets it reach the thread's next blocking call, same
   * as real deferred cancellation - NOT testcancel() right here: this isn't a
   * cancellation point under POSIX or glibc's own deferred mode, and calling it
   * here would let a pthread_exit land while, say, a lock taken between the
   * matching DISABLE and this call is still held. */
  sigset_t set;
  sigemptyset(&set);
  sigaddset(&set, ATOM_CANCEL_SIGNAL);
  if (state == PTHREAD_CANCEL_DISABLE) {
    pthread_sigmask(SIG_BLOCK, &set, NULL);
  } else if (old == PTHREAD_CANCEL_DISABLE) {
    pthread_sigmask(SIG_UNBLOCK, &set, NULL);
  }
  return 0;
}

void pthread_testcancel(void) {
  if (!g_self_slot)
    return;
  if (atomic_load(&g_self_slot->cancel_state) == PTHREAD_CANCEL_ENABLE &&
      atomic_load(&g_self_slot->cancel_requested)) {
    pthread_exit(PTHREAD_CANCELED);
  }
}

#define ATOM_COND_WAIT_POLL_NS (100L * 1000 * 1000) /* 100ms */

int atom_pthread_cond_wait_compat(pthread_cond_t *cond, pthread_mutex_t *mutex) {
  for (;;) {
    pthread_testcancel();

    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    ts.tv_nsec += ATOM_COND_WAIT_POLL_NS;
    if (ts.tv_nsec >= 1000000000L) {
      ts.tv_sec += 1;
      ts.tv_nsec -= 1000000000L;
    }

    int rc = pthread_cond_timedwait(cond, mutex, &ts);
    if (rc == 0)
      return 0; /* genuinely signalled */
    if (rc != ETIMEDOUT && rc != EINTR)
      return rc; /* a real error */
    /* timed out, or our own cancel signal interrupted the wait: loop back
     * around to pthread_testcancel() and wait again */
  }
}

#define ATOM_RECV_POLL_MS 100

ssize_t atom_recv_compat(int sockfd, void *buf, size_t len, int flags) {
  /* A cancel sent while this thread is off handling a packet (not blocked in recv) gets
   * consumed by the no-op signal handler with nothing left to show for it - the next recv()
   * then blocks with no timeout and never notices. After a TEARDOWN nothing more arrives to
   * wake it via EINTR either, so it would hang forever (and so would the pthread_join on it).
   * Poll for readiness first, rechecking pthread_testcancel() on every pass, the same pattern
   * atom_usleep_compat/atom_pthread_cond_wait_compat already use - only call the real,
   * possibly-blocking recv() once data is actually there. */
  for (;;) {
    pthread_testcancel();
    struct pollfd pfd = {.fd = sockfd, .events = POLLIN};
    int pr = poll(&pfd, 1, ATOM_RECV_POLL_MS);
    if (pr < 0) {
      if (errno == EINTR)
        continue;
      return -1;
    }
    if (pr > 0)
      break;
  }
  ssize_t result = recv(sockfd, buf, len, flags);
  if (result < 0 && errno == EINTR)
    pthread_testcancel(); /* no-op unless a cancel is actually pending */
  return result;
}

#define ATOM_USLEEP_CHUNK_US 50000u /* 50ms */

int atom_usleep_compat(useconds_t usec) {
  useconds_t remaining = usec;
  while (remaining > 0) {
    pthread_testcancel();
    useconds_t this_chunk = remaining < ATOM_USLEEP_CHUNK_US ? remaining : ATOM_USLEEP_CHUNK_US;
    usleep(this_chunk); /* the real usleep */
    remaining -= this_chunk;
  }
  pthread_testcancel();
  return 0;
}

#endif /* __ANDROID__ */
