package app.immichtv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.tv.material3.Text
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

data class TabSpec(val id: String, val label: String)

/**
 * The Amazon-Photos-style text tab bar shown at the top of every top-level screen. The selected tab
 * is tinted with the accent colour; the focused tab gets a soft pill so it is obvious from the couch.
 * [selectedFocus] lets the screen below send focus back up to the current tab.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TopTabBar(
    tabs: List<TabSpec>,
    selectedId: String,
    onSelect: (TabSpec) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
    selectedFocus: FocusRequester? = null,
    trailingText: String? = null,
    onSlideshow: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(44.dp)
            .padding(horizontal = Dimens.ScreenPaddingHorizontal)
            // Coming up from the content lands on the current tab rather than whichever is nearest.
            // focusProperties applies to the focus target that follows it, so it precedes the group.
            .focusProperties { enter = { selectedFocus ?: FocusRequester.Default } }
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { tab ->
            TabLabel(
                text = tab.label,
                selected = tab.id == selectedId,
                onClick = { onSelect(tab) },
                modifier = if (tab.id == selectedId && selectedFocus != null) Modifier.focusRequester(selectedFocus) else Modifier,
            )
        }
        Box(modifier = Modifier.weight(1f))
        if (trailingText != null) {
            Text(
                text = trailingText,
                fontSize = 15.sp,
                color = ImmichColors.TextSecondary,
                modifier = Modifier.padding(end = 10.dp),
            )
        }
        if (onSlideshow != null) TabIcon(AppIcons.Slideshow, onClick = onSlideshow)
        TabIcon(AppIcons.Search, onClick = onSearch)
        TabIcon(AppIcons.Settings, onClick = onSettings)
    }
}

@Composable
private fun TabLabel(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = modifier
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(20.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 17.sp,
            fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                focused -> Color.White
                selected -> ImmichColors.Primary
                else -> ImmichColors.TextSecondary
            },
        )
    }
}

@Composable
private fun TabIcon(icon: ImageVector, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(36.dp)
            .background(if (focused) Color.White.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(18.dp))
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            imageVector = icon,
            contentDescription = null,
            colorFilter = ColorFilter.tint(if (focused) Color.White else ImmichColors.TextSecondary),
            modifier = Modifier.size(22.dp),
        )
    }
}
