package com.example

import com.example.core.AutoPunctuator
import com.example.core.SpeechLocale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoPunctuatorTest {

    @Test
    fun bengaliStatement_addsDari() {
        val result = AutoPunctuator.process(
            rawText = "আমি আজ বাজারে যাচ্ছি",
            preferredLocale = SpeechLocale.BN_BD,
            enableAutoPunctuation = true,
            enableVoiceCommands = true,
        )
        assertEquals("আমি আজ বাজারে যাচ্ছি।", result)
    }

    @Test
    fun bengaliQuestion_addsQuestionMark() {
        val result = AutoPunctuator.process(
            rawText = "তুমি কেমন আছো",
            preferredLocale = SpeechLocale.BN_BD,
            enableAutoPunctuation = true,
            enableVoiceCommands = true,
        )
        assertEquals("তুমি কেমন আছো?", result)
    }

    @Test
    fun bengaliVoiceCommands_replaceCorrectly() {
        val result = AutoPunctuator.process(
            rawText = "হ্যালো কমা কেমন আছো প্রশ্নবোধক নতুন লাইন আমি ভালো আছি দাঁড়ি",
            preferredLocale = SpeechLocale.BN_BD,
            enableAutoPunctuation = true,
            enableVoiceCommands = true,
        )
        assertTrue(result.contains("হ্যালো, কেমন আছো?"))
        assertTrue(result.contains("\nআমি ভালো আছি।"))
    }

    @Test
    fun englishSentence_capitalizesAndAddsPeriod() {
        val result = AutoPunctuator.process(
            rawText = "i am testing the floating voice bubble",
            preferredLocale = SpeechLocale.EN_US,
            enableAutoPunctuation = true,
            enableVoiceCommands = true,
        )
        assertEquals("I am testing the floating voice bubble.", result)
    }

    @Test
    fun englishQuestion_addsQuestionMark() {
        val result = AutoPunctuator.process(
            rawText = "where are you going today",
            preferredLocale = SpeechLocale.EN_US,
            enableAutoPunctuation = true,
            enableVoiceCommands = true,
        )
        assertEquals("Where are you going today?", result)
    }

    @Test
    fun englishVoiceCommands_replaceCorrectly() {
        val result = AutoPunctuator.process(
            rawText = "hello comma i love voice typing full stop new line how are you question mark",
            preferredLocale = SpeechLocale.EN_US,
            enableAutoPunctuation = true,
            enableVoiceCommands = true,
        )
        assertEquals("Hello, I love voice typing.\nHow are you?", result)
    }
}
