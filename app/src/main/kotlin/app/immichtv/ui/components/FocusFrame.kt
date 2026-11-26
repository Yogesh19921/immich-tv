package app.immichtv.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import androidx.compose.foundation.shape.RoundedCornerShape

/**
 * The TV focus treatment used across the app (modelled on Amazon Photos): the focused item grows a
 * little, gets a crisp white outline and is drawn above its neighbours. No shadows or blur, which are
 * expensive on the Fire TV Stick's GPU. Idle items carry no graphics layer at all: the layer, clip
 * and z-order are only added while an item is focused or still animating back to rest.
 */
@Composable
fun Modifier.focusFrame(
    focused: Boolean,
    shape: Shape = RoundedCornerShape(Dimens.TileCorner),
    focusedScale: Float = Dimens.FocusScale,
): Modifier {
    val scale = remember { Animatable(1f) }
    LaunchedEffect(focused) {
        if (focused || scale.value != 1f) {
            scale.animateTo(if (focused) focusedScale else 1f, tween(durationMillis = 110))
        }
    }
    val active = focused || scale.value != 1f
    if (!active) return this
    return this
        .zIndex(1f)
        .graphicsLayer {
            val s = scale.value
            scaleX = s
            scaleY = s
        }
        .clip(shape)
        .then(if (focused) Modifier.border(Dimens.FocusBorder, ImmichColors.FocusOutline, shape) else Modifier)
}
