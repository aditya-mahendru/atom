package com.atom.app.timers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderStoreTest {
    @Test
    fun `starts empty`() {
        val store = ReminderStore(FakeSharedPreferences())

        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `added reminders round-trip through the same store`() {
        val store = ReminderStore(FakeSharedPreferences())
        val reminder = Reminder("1", "pasta", ReminderKind.TIMER, 1000L)

        store.add(reminder)

        assertEquals(listOf(reminder), store.all())
    }

    @Test
    fun `survives being re-read from the same underlying prefs, like a process restart`() {
        val prefs = FakeSharedPreferences()
        val reminder = Reminder("1", "pasta", ReminderKind.TIMER, 1000L)
        ReminderStore(prefs).add(reminder)

        val reopened = ReminderStore(prefs)

        assertEquals(listOf(reminder), reopened.all())
    }

    @Test
    fun `adding multiple reminders keeps all of them`() {
        val store = ReminderStore(FakeSharedPreferences())
        val first = Reminder("1", "pasta", ReminderKind.TIMER, 1000L)
        val second = Reminder("2", "wake up", ReminderKind.ALARM, 2000L)

        store.add(first)
        store.add(second)

        assertEquals(listOf(first, second), store.all())
    }

    @Test
    fun `removing by id only removes that one reminder`() {
        val store = ReminderStore(FakeSharedPreferences())
        val first = Reminder("1", "pasta", ReminderKind.TIMER, 1000L)
        val second = Reminder("2", "wake up", ReminderKind.ALARM, 2000L)
        store.add(first)
        store.add(second)

        store.remove("1")

        assertEquals(listOf(second), store.all())
    }

    @Test
    fun `removing an id that doesn't exist is a no-op`() {
        val store = ReminderStore(FakeSharedPreferences())
        val reminder = Reminder("1", "pasta", ReminderKind.TIMER, 1000L)
        store.add(reminder)

        store.remove("no-such-id")

        assertEquals(listOf(reminder), store.all())
    }

    @Test
    fun `unreadable stored JSON is treated as no reminders, not a crash`() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("reminders", "not valid json").commit()
        val store = ReminderStore(prefs)

        assertTrue(store.all().isEmpty())
    }

    @Test
    fun `adding after unreadable stored JSON still works`() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putString("reminders", "not valid json").commit()
        val store = ReminderStore(prefs)
        val reminder = Reminder("1", "pasta", ReminderKind.TIMER, 1000L)

        store.add(reminder)

        assertEquals(listOf(reminder), store.all())
    }
}
