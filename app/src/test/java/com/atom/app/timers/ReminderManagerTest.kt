package com.atom.app.timers

import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val BEFORE_ANY_TEST_REMINDER: Clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)

class ReminderManagerTest {
    private fun manager(): Triple<ReminderManager, ReminderStore, FakeAlarmScheduler> {
        val store = ReminderStore(FakeSharedPreferences())
        val scheduler = FakeAlarmScheduler()
        return Triple(ReminderManager(store, scheduler), store, scheduler)
    }

    @Test
    fun `create both persists and schedules, never one without the other`() {
        val (manager, store, scheduler) = manager()

        val reminder = manager.create("pasta", ReminderKind.TIMER, 1000L)!!

        assertEquals(listOf(reminder), store.all())
        assertEquals(listOf(reminder), scheduler.scheduled)
    }

    @Test
    fun `create persists nothing if the OS alarm couldn't be scheduled`() {
        val store = ReminderStore(FakeSharedPreferences())
        val manager = ReminderManager(store, FakeAlarmScheduler(schedulingAllowed = false))

        val created = manager.create("pasta", ReminderKind.TIMER, 1000L)

        assertNull(created)
        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `cancelByName both un-schedules and removes from the store`() {
        val (manager, store, scheduler) = manager()
        val reminder = manager.create("pasta", ReminderKind.TIMER, 1000L)!!

        val cancelled = manager.cancelByName("pasta")

        assertEquals(reminder, cancelled)
        assertTrue(store.all().isEmpty())
        assertEquals(listOf(reminder.id), scheduler.cancelledIds)
    }

    @Test
    fun `cancelByName matches case-insensitively`() {
        val (manager, _, _) = manager()
        manager.create("Pasta Timer", ReminderKind.TIMER, 1000L)

        val cancelled = manager.cancelByName("pasta timer")

        assertEquals("Pasta Timer", cancelled?.name)
    }

    @Test
    fun `cancelByName for a name that doesn't exist cancels nothing`() {
        val (manager, _, scheduler) = manager()

        val cancelled = manager.cancelByName("no such timer")

        assertNull(cancelled)
        assertTrue(scheduler.cancelledIds.isEmpty())
    }

    @Test
    fun `consume both un-schedules and removes - a reminder is one-shot`() {
        val (manager, store, scheduler) = manager()
        val reminder = manager.create("pasta", ReminderKind.TIMER, 1000L)!!

        manager.consume(reminder.id)

        assertTrue(store.all().isEmpty())
        assertEquals(listOf(reminder.id), scheduler.cancelledIds)
    }

    @Test
    fun `list reflects every reminder currently in the store`() {
        val (manager, _, _) = manager()
        manager.create("pasta", ReminderKind.TIMER, 1000L)
        manager.create("wake up", ReminderKind.ALARM, 2000L)

        assertEquals(2, manager.list().size)
    }

    @Test
    fun `rescheduleAll re-registers every persisted reminder's alarm`() {
        val store = ReminderStore(FakeSharedPreferences())
        val firstScheduler = FakeAlarmScheduler()
        val manager = ReminderManager(store, firstScheduler, BEFORE_ANY_TEST_REMINDER)
        manager.create("pasta", ReminderKind.TIMER, 1000L)
        manager.create("wake up", ReminderKind.ALARM, 2000L)

        // Simulates a process restart: a fresh scheduler with nothing scheduled yet, but the same
        // underlying store.
        val freshScheduler = FakeAlarmScheduler()
        val restarted = ReminderManager(store, freshScheduler, BEFORE_ANY_TEST_REMINDER)

        restarted.rescheduleAll()

        assertEquals(2, freshScheduler.scheduled.size)
        assertEquals(store.all().toSet(), freshScheduler.scheduled.toSet())
    }

    @Test
    fun `rescheduleAll removes a reminder whose fire time has already passed, rather than ringing it immediately`() {
        val store = ReminderStore(FakeSharedPreferences())
        val manager = ReminderManager(store, FakeAlarmScheduler(), BEFORE_ANY_TEST_REMINDER)
        manager.create("pasta", ReminderKind.TIMER, 1000L)

        // Now well after the reminder's fire time - simulates the device/app being unavailable
        // past when it was due.
        val laterScheduler = FakeAlarmScheduler()
        val later = ReminderManager(store, laterScheduler, Clock.fixed(Instant.ofEpochMilli(5000L), ZoneOffset.UTC))

        later.rescheduleAll()

        assertTrue(store.all().isEmpty())
        assertTrue(laterScheduler.scheduled.isEmpty())
    }

    @Test
    fun `rescheduleAll removes a reminder that fails to reschedule, instead of leaving it looking active`() {
        val store = ReminderStore(FakeSharedPreferences())
        val manager = ReminderManager(store, FakeAlarmScheduler(), BEFORE_ANY_TEST_REMINDER)
        manager.create("pasta", ReminderKind.TIMER, 1000L)

        val deniedScheduler = FakeAlarmScheduler(schedulingAllowed = false)
        val restarted = ReminderManager(store, deniedScheduler, BEFORE_ANY_TEST_REMINDER)

        restarted.rescheduleAll()

        assertTrue(store.all().isEmpty())
    }
}
