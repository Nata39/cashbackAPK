package ru.nata.cashback

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import ru.nata.cashback.core.categoryIcon

@Composable internal fun CategorySymbol(name: String, modifier: Modifier = Modifier) {
    Icon(painterResource(CategoryIcons.drawable(categoryIcon(name))), contentDescription = null,
        modifier = modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
}

@Composable internal fun CategoryLabel(name: String, modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyLarge) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        CategorySymbol(name)
        Text(name, Modifier.weight(1f), style = style)
    }
}
