package com.example.cameratranslator.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TraditionalChineseConverterTest {
    private val converter = TraditionalChineseConverter { File("src/main/assets/opencc/$it").inputStream() }

    @Test
    fun picksCharacterByContext() {
        assertEquals("頭髮", converter.convert("头发"))
        assertEquals("發現", converter.convert("发现"))
        assertEquals("麵條", converter.convert("面条"))
        assertEquals("後面", converter.convert("后面"))
        assertEquals("皇后", converter.convert("皇后"))
    }

    @Test
    fun usesTaiwanWording() {
        assertEquals("軟體", converter.convert("软件"))
        assertEquals("網路", converter.convert("网络"))
    }

    @Test
    fun keepsOtherTextUntouched() {
        assertEquals("", converter.convert(""))
        assertEquals("ABC 123 カメラ 😀", converter.convert("ABC 123 カメラ 😀"))
        assertEquals("歡迎\n光臨", converter.convert("欢迎\n光临"))
    }

    @Test
    fun matchesOpenCcReferenceCases() {
        val cases = javaClass.getResource("/opencc_s2twp_cases.tsv")!!.readText().lines().filter { it.isNotEmpty() }
        assertTrue(cases.isNotEmpty())
        cases.forEach {
            val (input, expected) = it.split('\t')
            assertEquals(expected, converter.convert(input))
        }
    }
}
