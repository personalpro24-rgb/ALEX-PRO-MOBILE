package ru.alexpro.mobile
import org.junit.Assert.*
import org.junit.Test
class AnswerFormattingTest{
    @Test fun danglingList(){assertEquals("1. Ответ.",AnswerFormatting.finish("1. Ответ.\n\n8. **"))}
    @Test fun markdown(){assertEquals("Ответ: текст",AnswerFormatting.plain("**Ответ:** текст"))}
    @Test fun adjacentRepeat(){assertEquals("Привет\nДальше.",AnswerFormatting.finish("Привет\nПривет\nДальше."))}
}
