package app.immichtv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.ui.theme.ImmichColors

/** The dark rounded pill that confirms or reports an action ("Added to favourites"). */
@Composable
fun ToastPill(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 16.sp,
        color = ImmichColors.TextPrimary,
        modifier = modifier
            .background(Color(0xE61A2130), RoundedCornerShape(24.dp))
            .padding(horizontal = 22.dp, vertical = 10.dp),
    )
}
