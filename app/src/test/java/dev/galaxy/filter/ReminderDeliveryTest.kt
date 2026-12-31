package dev.galaxy.filter

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.Person
import android.os.Looper
import android.os.Process
import android.service.notification.StatusBarNotification
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ReminderDeliveryTest {
    @Test fun activeSlackNotificationTriggersPrivateReminderAndCancelsOnRemoval() {
        val app = RuntimeEnvironment.getApplication() as FilterApp
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val service = Robolectric.buildService(SlackListener::class.java).create()
        val listener = service.get()
        val manager = app.getSystemService(NotificationManager::class.java)
        app.getSharedPreferences("reminders", 0).edit().putString("rules",
            """[{"name":"Tester","minutes":1,"enabled":true}]""").apply()
        assertEquals(1, app.store.sampleRules.single().minutes)
        val style = Notification.MessagingStyle(Person.Builder().setName("Me").build())
            .addMessage("private text", 1L, Person.Builder().setName("Tester").build())
        val n = Notification.Builder(app, "test").setStyle(style).build()
        val posted = StatusBarNotification("com.Slack", "com.Slack", 7, null, 1000, 1,
            0, n, Process.myUserHandle(), 1L)
        val key = shadowOf(listener).addActiveNotification(posted)
        listener.onListenerConnected()
        val main = shadowOf(Looper.getMainLooper())
        main.idleFor(Duration.ofSeconds(59))
        assertTrue(manager.activeNotifications.isEmpty())
        main.idleFor(Duration.ofSeconds(2))
        val alert = manager.activeNotifications.single().notification
        assertEquals(REMINDER_CHANNEL, alert.channelId)
        assertEquals(Notification.VISIBILITY_PRIVATE, alert.visibility)
        assertFalse(alert.extras.toString().contains("private text"))
        assertEquals("이번 반복 중지", alert.actions.single().title)
        val original = listener.activeNotifications.single()
        listener.cancelNotification(key)
        listener.onNotificationRemoved(original)
        main.idleFor(Duration.ofMinutes(2))
        assertTrue(manager.activeNotifications.isEmpty())
        service.destroy()
    }

    @Test fun stepTestsUseDistinctNotificationChannels() {
        val app = RuntimeEnvironment.getApplication() as FilterApp
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val manager = app.getSystemService(NotificationManager::class.java)
        app.reminders.testStep(AlertLevel.VIBRATE)
        val vibration = manager.getNotificationChannel(manager.activeNotifications.single().notification.channelId)
        assertTrue(vibration.shouldVibrate())
        assertNull(vibration.sound)
        app.reminders.testStep(AlertLevel.ALARM)
        val alarm = manager.getNotificationChannel(manager.activeNotifications.single().notification.channelId)
        assertNotEquals(vibration.id, alarm.id)
        assertEquals(android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM), alarm.sound)
        assertFalse(alarm.canBypassDnd())
    }
}
