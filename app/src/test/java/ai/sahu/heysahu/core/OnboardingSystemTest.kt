package ai.sahu.heysahu.core

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OnboardingSystemTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    @Before fun reset() {
        // Each Robolectric Application has a new data directory; discard the process singleton between cases.
        SahuPrefs::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        app.getSharedPreferences(SahuPrefs.FILE, Context.MODE_PRIVATE).edit().clear().commit()
    }
    @Test fun draftSurvivesANewStoreAndClearsAfterCompletion() {
        val d = OnboardingDraft(4, "Vamsi", true, true)
        OnboardingDraftStore(app).save(d)
        assertEquals(d, OnboardingDraftStore(app).load())
        assertEquals("Vamsi", OnboardingDraftStore(app).load().back().name)
        OnboardingDraftStore(app).clear()
        assertEquals(OnboardingDraft(), OnboardingDraftStore(app).load())
    }
    @Test fun resetClearsDraftAndOutOfRangeStepsAreClamped() {
        OnboardingDraftStore(app).save(OnboardingDraft(99, "Test", true, true))
        assertEquals(5, OnboardingDraftStore(app).load().step)
        SahuPrefs.get(app).clear()
        assertEquals(OnboardingDraft(), OnboardingDraftStore(app).load())
    }
    @Test fun microphoneStatusTracksRealPermissionGrantAndRevocation() {
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        assertFalse(SetupPermissions.read(app).microphone)
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO)
        assertTrue(SetupPermissions.read(app).microphone)
        shadowOf(app).denyPermissions(Manifest.permission.RECORD_AUDIO)
        assertFalse(SetupPermissions.read(app).microphone)
    }
    @Test fun notificationsRequireRuntimeAndAppAndChannelAccess() {
        val manager = app.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(true)
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(SetupPermissions.read(app).notifications)
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(SetupPermissions.read(app).notifications)
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(SetupPermissions.read(app).notifications)
        shadowOf(manager).setNotificationsEnabled(true)
        manager.createNotificationChannel(NotificationChannel("wake", "Wake word", NotificationManager.IMPORTANCE_NONE))
        assertFalse(SetupPermissions.read(app).notifications)
    }
    @Test @Config(sdk = [32]) fun preAndroid13StillHonorsNotificationSettings() {
        val manager = app.getSystemService(NotificationManager::class.java)
        shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(SetupPermissions.read(app).notifications)
        shadowOf(manager).setNotificationsEnabled(true)
        assertTrue(SetupPermissions.read(app).notifications)
    }
    @Test fun completedSetupSurvivesSettingsSingletonRecreation() {
        OnboardingDraftStore(app).save(OnboardingDraft(5, "", false, false))
        OnboardingDraftStore(app).clear()
        SahuPrefs.get(app).setOnboardingDone(true)
        SahuPrefs::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
        assertTrue(SahuPrefs.get(app).state.value.onboardingDone)
        assertEquals(OnboardingDraft(), OnboardingDraftStore(app).load())
    }
    @Test fun freshDataStartsAtStepOneAndDoesNotGrantListeningConsent() {
        assertEquals(OnboardingDraft(), OnboardingDraftStore(app).load())
        assertFalse(SahuPrefs.get(app).state.value.onboardingDone)
        assertFalse(OnboardingDraftStore(app).load().keepWake)
    }

}
