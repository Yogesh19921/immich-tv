package app.immichtv.ui.people

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.core.data.PersonItem
import app.immichtv.core.media.MediaUrls
import app.immichtv.ui.common.Load
import app.immichtv.ui.common.LoadContent
import app.immichtv.ui.common.countLabel
import app.immichtv.ui.components.FocusGrid
import app.immichtv.ui.components.FocusCard
import app.immichtv.ui.components.MessageState
import app.immichtv.ui.components.TopLevelScaffold
import app.immichtv.ui.components.TopTab
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors
import coil3.compose.AsyncImage

/** The People tab: slate panels with a round face and the name, four per row (Amazon Photos style). */
@Composable
fun PeopleScreen(
    state: Load<List<PersonItem>>,
    media: MediaUrls,
    onRetry: () -> Unit,
    onTab: (TopTab) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onOpenPerson: (PersonItem) -> Unit,
) {
    val people = (state as? Load.Loaded)?.value
    TopLevelScaffold(
        selected = TopTab.People,
        onTab = onTab,
        onSearch = onSearch,
        onSettings = onSettings,
        trailingText = people?.takeIf { it.isNotEmpty() }?.let { countLabel(R.plurals.immich_people_count, it.size) },
    ) {
        LoadContent(state, onRetry, stringResource(R.string.error_loading), stringResource(R.string.retry)) { list ->
            if (list.isEmpty()) {
                MessageState(stringResource(R.string.immich_no_people_found), Modifier)
            } else {
                FocusGrid(
                    items = list,
                    keyOf = { it.id },
                    columns = 4,
                    spacing = 8.dp,
                    contentPadding = PaddingValues(horizontal = Dimens.ScreenPaddingHorizontal, vertical = 10.dp),
                ) { person, focus ->
                    PersonPanel(
                        faceUrl = media.personThumbnail(person.id),
                        name = person.name.ifBlank { stringResource(R.string.immich_unknown) },
                        modifier = focus,
                        onClick = { onOpenPerson(person) },
                    )
                }
            }
        }
    }
}

@Composable
private fun PersonPanel(faceUrl: String, name: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FocusCard(
        onClick = onClick,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(78.dp)
            .background(ImmichColors.Surface, RoundedCornerShape(6.dp)),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AsyncImage(
                model = faceUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(56.dp).clip(CircleShape).background(ImmichColors.SurfaceVariant),
            )
            Text(name, fontSize = 17.sp, color = ImmichColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
