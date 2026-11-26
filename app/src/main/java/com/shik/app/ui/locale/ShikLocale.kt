package com.shik.app.ui.locale

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

enum class ShikLanguage(val tag: String) {
    Persian("fa"),
    English("en");

    companion object {
        fun fromTag(tag: String?): ShikLanguage =
            if (tag == English.tag) English else Persian
    }
}

val LocalShikLanguage = staticCompositionLocalOf { ShikLanguage.Persian }

@Composable
fun ShikAppRoot(
    language: ShikLanguage = ShikLanguage.Persian,
    content: @Composable () -> Unit
) {
    val direction = remember(language) {
        if (language == ShikLanguage.Persian) LayoutDirection.Rtl else LayoutDirection.Ltr
    }

    CompositionLocalProvider(
        LocalShikLanguage provides language,
        LocalLayoutDirection provides direction,
        content = content
    )
}

@Composable
fun shikString(persian: String, english: String): String {
    return if (LocalShikLanguage.current == ShikLanguage.Persian) persian else english
}
