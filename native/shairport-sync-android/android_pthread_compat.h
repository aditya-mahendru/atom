#ifndef ATOM_ANDROID_PTHREAD_COMPAT_H
#define ATOM_ANDROID_PTHREAD_COMPAT_H

/* Bionic (Android's libc) implements no POSIX thread cancellation at all:
 * pthread_cancel/pthread_setcancelstate/pthread_testcancel and
 * PTHREAD_CANCEL_* are simply undeclared, and pthread_attr_setinheritsched
 * is missing too. This header is force-included (-include) ahead of every
 * translation unit so callers see working declarations without being
 * patched individually; android_pthread_compat.c has the implementation.
 *
 * The scheme is cooperative, not asynchronous: a cancelled thread only
 * actually exits at its own next pthread_testcancel() call (same as glibc's
 * PTHREAD_CANCEL_DEFERRED mode - nothing here needs PTHREAD_CANCEL_ASYNCHRONOUS).
 * A dedicated realtime signal is used purely to interrupt whatever blocking
 * syscall the target thread is in (EINTR) so it reaches its next
 * pthread_testcancel() promptly instead of only at its next natural wakeup.
 */

#if defined(__ANDROID__)

#include <pthread.h>

#ifdef __cplusplus
extern "C" {
#endif

#define PTHREAD_CANCEL_ENABLE 0
#define PTHREAD_CANCEL_DISABLE 1
#define PTHREAD_CANCELED ((void *)-1)

#ifndef PTHREAD_INHERIT_SCHED
#define PTHREAD_INHERIT_SCHED 0
#endif
#ifndef PTHREAD_EXPLICIT_SCHED
#define PTHREAD_EXPLICIT_SCHED 1
#endif

/* Bionic has no scheduler-inheritance attribute to set; this is a harmless
 * no-op; nothing in shairport-sync depends on the policy actually applying. */
static inline int pthread_attr_setinheritsched(pthread_attr_t *attr, int inheritsched) {
  (void)attr;
  (void)inheritsched;
  return 0;
}

int atom_pthread_create_compat(pthread_t *thread, const pthread_attr_t *attr,
                                void *(*start_routine)(void *), void *arg);
#define pthread_create atom_pthread_create_compat

int pthread_cancel(pthread_t thread);
int pthread_setcancelstate(int state, int *oldstate);
void pthread_testcancel(void);

/* pthread_cond_wait is a POSIX cancellation point on a real implementation -
 * cancelling a thread blocked in it is supposed to make it return immediately
 * (with the mutex reacquired) without the application needing its own
 * pthread_testcancel() call. Bionic's pthread_cond_wait has no such hook, and
 * (confirmed empirically - a cancel signal alone does not get a thread back
 * out of it) silently retries its internal futex wait on EINTR, so the
 * signal-only approach above doesn't reach a cancelled thread parked in one.
 * Redirected to a short, timed polling loop instead, each iteration ending in
 * pthread_testcancel(). */
int atom_pthread_cond_wait_compat(pthread_cond_t *cond, pthread_mutex_t *mutex);
#define pthread_cond_wait atom_pthread_cond_wait_compat

/* recv() is a POSIX cancellation point too, on a real implementation a thread
 * blocked in it unwinds there directly, with no pthread_testcancel() call of
 * its own needed - and several of shairport-sync's own per-connection RTP
 * receiver threads (rtp.c's timing/control/audio loops) rely on exactly that:
 * their `while (1) { recv(...); ... }` loops never call pthread_testcancel()
 * themselves. Bionic's recv() has no such hook either, so without this, a
 * cancel signal just interrupts the blocking recv() with EINTR and the loop
 * immediately calls recv() again, with the thread never actually exiting -
 * confirmed empirically: a session's TEARDOWN would send the cancel signal,
 * log "error receiving a packet" once, then those threads stay alive forever,
 * and shairport-sync then refuses the next incoming connection outright
 * ("session interruption not allowed") because the previous one's threads
 * never finished joining. Redirected to check pthread_testcancel() right
 * after an EINTR return, same spirit as the pthread_cond_wait fix above. */
#include <sys/socket.h>
ssize_t atom_recv_compat(int sockfd, void *buf, size_t len, int flags);
#define recv atom_recv_compat

/* usleep() is used throughout shairport-sync's own thread loops (rtp.c,
 * common.c, audio_alsa.c, ap2_event_receiver.c, ...), several explicitly
 * commented "a cancellation point" - true on glibc/Linux (a long-standing
 * extension, not strict POSIX), not on Bionic. Confirmed this is a real,
 * reachable bug, not just a theoretical one: rtp_timing_sender's own
 * usleep(3000000) loop (rtp.c) has no pthread_testcancel() of its own either,
 * and a single interrupting signal races against whichever of sendto()/
 * usleep() the thread happens to be in at the moment - if it lands outside
 * the usleep() call, the thread just loops back into a fresh, uninterrupted
 * usleep(3000000), and whatever joins it (here, the timing receiver thread's
 * own cleanup handler, cancelling+joining this same thread as part of its
 * own pthread_exit unwind) blocks for however long that takes, chaining the
 * hang outward. Redirected to a short polling loop, same approach as
 * pthread_cond_wait above - removes the race entirely rather than trying to
 * win it. */
#include <unistd.h>
int atom_usleep_compat(useconds_t usec);
#define usleep atom_usleep_compat

#ifdef __cplusplus
}
#endif

#endif /* __ANDROID__ */

#endif /* ATOM_ANDROID_PTHREAD_COMPAT_H */
