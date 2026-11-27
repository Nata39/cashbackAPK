package ru.nata.cashback.core

data class OcrCardText(val headline: String, val detail: String)
data class OcrScreenshot(val text: String, val cards: List<OcrCardText>)
