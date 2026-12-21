package ru.alexpro.mobile
import org.junit.Assert.*
import org.junit.Test
class RussianSpeechTest {
    @Test fun integers(){
        assertEquals("один", RussianSpeech.normalize("1"))
        assertEquals("двадцать три", RussianSpeech.normalize("23"))
        assertEquals("две тысячи пятьсот", RussianSpeech.normalize("2 500"))
        assertEquals("сто одиннадцать тысяч", RussianSpeech.normalize("111000"))
        assertEquals("один миллион", RussianSpeech.normalize("1000000"))
    }
    @Test fun fractionalAndPercent(){
        assertEquals("минус три запятая один четыре",RussianSpeech.normalize("-3.14"))
        assertEquals("пятьдесят процентов",RussianSpeech.normalize("50%"))
        assertEquals("двадцать один процент",RussianSpeech.normalize("21 %"))
        assertEquals("ноль ноль семь",RussianSpeech.normalize("007"))
        assertFalse(RussianSpeech.normalize("1. Привет ٢,٥ и 2026").any{it.isDigit()})
    }
}
