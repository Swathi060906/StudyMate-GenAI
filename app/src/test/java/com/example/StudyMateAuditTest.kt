package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.DocumentStatus
import com.example.data.NoteCategory
import com.example.data.UserProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StudyMateAuditTest {

    @Test
    fun `firebase config resources exist and are non-blank`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbId = context.getString(R.string.firestore_database_id)
        val appName = context.getString(R.string.app_name)
        assertEquals("AI StudyMate", appName)
        assertTrue("Expected non-blank firestore_database_id", dbId.isNotBlank())
        assertTrue("Expected named DB, not (default)", dbId != "(default)")
    }

    @Test
    fun `user profile defaults and firstName extraction are safe`() {
        val profile = UserProfile(
            userId = "uid_123",
            fullName = "Swathi Nair",
            email = "swathi060906@gmail.com"
        )
        assertEquals("Swathi", profile.firstName)
        assertFalse(profile.darkMode)
        assertEquals(1L, profile.streakDays)

        val blankName = UserProfile(fullName = "   ")
        assertEquals("Student", blankName.firstName)
    }

    @Test
    fun `enum deserialization safely falls back on unknown values`() {
        assertEquals(DocumentStatus.READY, DocumentStatus.safeValueOf("LEGACY_STATUS"))
        assertEquals(DocumentStatus.PROCESSING, DocumentStatus.safeValueOf("PROCESSING"))
        assertEquals(NoteCategory.NOTE, NoteCategory.safeValueOf("UNKNOWN"))
        assertEquals(NoteCategory.SUMMARY, NoteCategory.safeValueOf("SUMMARY"))
    }
}
