package ru.nata.cashback

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import ru.nata.cashback.core.normalized

/** Single-color vector marks. Keep color favicons in the bank preparation screen. */
@Composable internal fun MonochromeBankLogo(name: String, modifier: Modifier = Modifier) {
    val id = when (normalized(name)) {
        "райф", "райффайзен", "райффайзенбанк" -> R.drawable.bank_mark_raif
        "мкб", "московский кредитный банк" -> R.drawable.bank_mark_mkb
        "альфа", "альфа-банк", "альфа банк" -> R.drawable.bank_mark_alfa
        "втб" -> R.drawable.bank_mark_vtb
        "ozon", "озон", "ozon банк", "озон банк" -> R.drawable.bank_mark_ozon
        "сбер", "сбербанк" -> R.drawable.bank_mark_sber
        "т-банк", "т банк", "тбанк", "тинькофф", "тинькофф банк" -> R.drawable.bank_mark_tbank
        "яндекс", "яндекс банк", "яндексбанк" -> R.drawable.bank_mark_yandex
        else -> null
    }
    if (id != null) Icon(painterResource(id), null, modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
    else Icon(Icons.Outlined.AccountBalance, null, modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
}

@Composable internal fun BankLogo(name: String) {
    val id = when (name) {
        "Райф" -> R.drawable.bank_raif
        "МКБ" -> R.drawable.bank_mkb
        "Альфа" -> R.drawable.bank_alfa
        "ВТБ" -> R.drawable.bank_vtb
        "Озон" -> R.drawable.bank_ozon
        "Сбер" -> R.drawable.bank_sber
        "Т-Банк" -> R.drawable.bank_tbank
        "Яндекс" -> R.drawable.bank_yandex
        else -> 0
    }
    if (id != 0) Image(painterResource(id), "Логотип $name", Modifier.size(36.dp))
    else Icon(Icons.Outlined.AccountBalance, "Банк $name; логотип отсутствует", Modifier.size(36.dp))
}
