package com.qingcheng.mask.domain.text

fun interface TextTransliterator {
    fun transliterate(value: String): String
}
