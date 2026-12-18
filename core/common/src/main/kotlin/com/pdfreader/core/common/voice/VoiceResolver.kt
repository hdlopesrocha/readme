package com.pdfreader.core.common.voice

import com.pdfreader.core.common.model.ResolvedVoice
import com.pdfreader.core.common.model.SpeechLanguage
import com.pdfreader.core.common.model.TtsVoiceInfo
import com.pdfreader.core.common.model.VoiceAvailability
import com.pdfreader.core.common.model.VoiceGender
import java.util.Locale

/**
 * Conservative gender classification from voice names. Android's Voice API exposes no
 * gender, so only explicit tokens are trusted; everything else is UNKNOWN and the user can
 * still select the voice manually.
 */
object VoiceGenderClassifier {
    private val FEMALE_PARTS = listOf("female", "feminino", "feminina", "feminin", "woman", "mulher")
    private val MALE_PARTS = listOf("male", "masculino", "masculina", "masculin", "man", "homem")
    private val FEMALE_CODES = Regex("(^|[^a-z])f[1-4]([^a-z0-9]|$)")
    private val MALE_CODES = Regex("(^|[^a-z])m[1-4]([^a-z0-9]|$)")

    fun classify(voiceName: String, localeTag: String): VoiceGender {
        val lower = "$voiceName $localeTag".lowercase(Locale.ROOT)
        if (FEMALE_PARTS.any { lower.contains(it) } || FEMALE_CODES.containsMatchIn(lower)) return VoiceGender.FEMALE
        if (MALE_PARTS.any { lower.contains(it) } || MALE_CODES.containsMatchIn(lower)) return VoiceGender.MALE
        return VoiceGender.UNKNOWN
    }
}

/**
 * Strict voice resolution. A voice is only acceptable when its language AND region match
 * the requested [SpeechLanguage] exactly: Brazilian Portuguese voices are never used for
 * pt-PT and no voice from another language is substituted. Network-dependent voices are
 * never chosen automatically.
 */
object VoiceResolver {

    fun voicesForLanguage(voices: List<TtsVoiceInfo>, language: SpeechLanguage): List<TtsVoiceInfo> =
        voices.filter {
            it.language.equals(language.language, ignoreCase = true) &&
                it.region.equals(language.region, ignoreCase = true)
        }.sortedWith(compareBy<TtsVoiceInfo> { it.requiresNetwork }.thenBy { it.name })

    fun resolve(
        available: List<TtsVoiceInfo>,
        language: SpeechLanguage,
        preferredVoiceName: String?,
        preferredGender: VoiceGender = VoiceGender.UNKNOWN,
    ): ResolvedVoice {
        val matching = voicesForLanguage(available, language)
        if (matching.isEmpty()) {
            return ResolvedVoice(VoiceAvailability.LANGUAGE_NOT_SUPPORTED, null, language, preferredGender)
        }
        if (preferredVoiceName != null) {
            val selected = matching.firstOrNull { it.name == preferredVoiceName }
                ?: return ResolvedVoice(VoiceAvailability.SELECTED_VOICE_MISSING, null, language, preferredGender)
            if (selected.requiresNetwork) {
                return ResolvedVoice(VoiceAvailability.NO_LOCAL_VOICE, null, language, preferredGender)
            }
            return ResolvedVoice(VoiceAvailability.AVAILABLE, selected, language, preferredGender)
        }
        val local = matching.filter { !it.requiresNetwork }
        if (local.isEmpty()) {
            return ResolvedVoice(VoiceAvailability.NO_LOCAL_VOICE, null, language, preferredGender)
        }
        if (preferredGender == VoiceGender.UNKNOWN) {
            return ResolvedVoice(VoiceAvailability.AVAILABLE, best(local), language, preferredGender)
        }
        val explicit = local.filter { it.gender == preferredGender }
        if (explicit.isNotEmpty()) {
            return ResolvedVoice(VoiceAvailability.AVAILABLE, best(explicit), language, preferredGender)
        }
        val unknown = local.filter { it.gender == VoiceGender.UNKNOWN }
        if (unknown.isNotEmpty()) {
            // Gender metadata unavailable: pick the best unlabelled voice rather than blocking playback.
            return ResolvedVoice(VoiceAvailability.AVAILABLE, best(unknown), language, preferredGender)
        }
        return ResolvedVoice(VoiceAvailability.NO_LOCAL_VOICE, null, language, preferredGender)
    }

    private fun best(candidates: List<TtsVoiceInfo>): TtsVoiceInfo =
        candidates.sortedWith(
            compareByDescending<TtsVoiceInfo> { it.quality }
                .thenBy { it.latency }
                .thenBy { it.name },
        ).first()
}
