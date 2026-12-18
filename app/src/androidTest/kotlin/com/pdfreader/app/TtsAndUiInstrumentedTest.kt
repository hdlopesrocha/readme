package com.pdfreader.app

import android.Manifest
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.VoiceAvailability
import com.pdfreader.core.common.model.VoiceGender
import com.pdfreader.core.common.voice.VoiceResolver
import com.pdfreader.core.media.Media3PlaybackConnection
import com.pdfreader.core.media.PlaybackItem
import com.pdfreader.core.media.PlaybackStatus
import com.pdfreader.feature.tts.engine.AndroidTtsEngine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class TtsInstrumentedTest {

    @Test
    fun media3PlaybackServicePlaysGeneratedAudioToCompletion() = runBlocking<Unit> {
        val context: Context = ApplicationProvider.getApplicationContext()
        // Audio focus is only granted to a foreground application; keep MainActivity resumed while
        // the playback service starts from the user-facing app, as in real usage.
        val scenario = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        val connection = Media3PlaybackConnection(context)
        try {
            Thread.sleep(500)
            assertTrue("should connect to PdfPlaybackService", connection.connect())
            val wav = writeToneWav(File(context.cacheDir, "tts-tone.wav"), durationMs = 800)
            connection.setPlaylist(
                items = listOf(PlaybackItem(mediaId = "chunk-0", uri = Uri.fromFile(wav).toString(), title = "Chunk 0", subtitle = "test")),
                startMediaId = "chunk-0",
                startPositionMs = 0L,
                playWhenReady = true,
            )
            val ended = withTimeoutOrNull(20_000) {
                connection.snapshot.filter { it.status == PlaybackStatus.ENDED }.first()
            }
            assertNotNull("playback should reach ENDED, last snapshot: ${connection.snapshot.value}", ended)
            assertEquals("chunk-0", ended!!.currentMediaId)
            assertTrue("duration should be close to 800ms, was ${ended.durationMs}", ended.durationMs in 500L..1500L)
        } finally {
            connection.release()
            scenario.close()
        }
    }

    @Test
    fun deviceTtsVoicesAreInspectedAndMissingLanguagesAreNotSubstituted() = runBlocking<Unit> {
        val context: Context = ApplicationProvider.getApplicationContext()
        val engine = AndroidTtsEngine(context)
        try {
            val available = engine.ensureInitialized()
            val voices = engine.availableVoices()
            Log.i("TtsInstrumentedTest", "TTS engine available=$available voices=${voices.size} package=${engine.defaultEnginePackage()}")
            for (language in SpeechLanguage.entries) {
                val matching = VoiceResolver.voicesForLanguage(voices, language)
                val resolved = VoiceResolver.resolve(voices, language, null, VoiceGender.UNKNOWN)
                Log.i("TtsInstrumentedTest", "${language.tag}: matching=${matching.size} resolved=${resolved.availability} voice=${resolved.voice?.name} gender=${resolved.voice?.gender}")
                if (matching.isEmpty()) {
                    assertEquals(VoiceAvailability.LANGUAGE_NOT_SUPPORTED, resolved.availability)
                    assertEquals(null, resolved.voice)
                } else {
                    val voice = resolved.voice
                    if (voice != null) {
                        assertEquals(language.language, voice.language)
                        assertEquals(language.region, voice.region)
                    } else {
                        assertEquals(VoiceAvailability.NO_LOCAL_VOICE, resolved.availability)
                    }
                }
            }
            // Portuguese is only ever pt-PT: no voice returned for pt-PT may be a pt-BR voice.
            val pt = VoiceResolver.resolve(voices, SpeechLanguage.PT_PT, null, VoiceGender.FEMALE)
            pt.voice?.let { assertEquals("PT", it.region) }
        } finally {
            engine.shutdown()
        }
    }
}

@RunWith(AndroidJUnit4::class)
class UiSmokeTest {

    @get:Rule(order = 0)
    val permissionRule: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.POST_NOTIFICATIONS)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

    private fun waitForText(text: String, timeoutMs: Long = 10_000) {
        composeRule.waitUntil(timeoutMs) {
            composeRule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun fourMainDestinationsAreReachable() {
        waitForText("Your library is empty")
        composeRule.onNodeWithText("PDF Reader").assertIsDisplayed()

        composeRule.onNode(hasText("Audio") and hasClickAction()).performClick()
        waitForText("Recently opened documents")

        composeRule.onNode(hasText("Bookmarks") and hasClickAction()).performClick()
        waitForText("No bookmarks yet")

        composeRule.onNode(hasText("Settings") and hasClickAction()).performClick()
        waitForText("APPEARANCE")

        composeRule.onNode(hasText("Library") and hasClickAction()).performClick()
        waitForText("Your library is empty")
    }
}
