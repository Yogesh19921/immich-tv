package app.immichtv.ui.login

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import app.immichtv.R
import app.immichtv.ui.components.TvTextField
import app.immichtv.ui.theme.Dimens
import app.immichtv.ui.theme.ImmichColors

@Immutable
data class LoginUiState(
    val server: String = "",
    val email: String = "",
    val password: String = "",
    val busy: Boolean = false,
    @StringRes val errorRes: Int? = null,
)

@Composable
fun LoginScreen(
    state: LoginUiState,
    onServerChange: (String) -> Unit,
    onEmailChange: (String) -> Unit,
    onPasswordChange: (String) -> Unit,
    onSignIn: () -> Unit,
    onTryDemo: () -> Unit,
) {
    val serverFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { serverFocus.requestFocus() }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(ImmichColors.BackgroundTop, ImmichColors.Background))),
    ) {
        // Brand panel
        Column(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxHeight()
                .padding(start = Dimens.ScreenPaddingHorizontal, end = 24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = null,
                modifier = Modifier.size(88.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.displaySmall,
                color = ImmichColors.TextPrimary,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.login_tagline),
                style = MaterialTheme.typography.titleMedium,
                color = ImmichColors.TextSecondary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.login_unofficial),
                style = MaterialTheme.typography.bodySmall,
                color = ImmichColors.TextSecondary.copy(alpha = 0.7f),
            )
        }

        // Form
        Column(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxHeight()
                .padding(end = Dimens.ScreenPaddingHorizontal),
            verticalArrangement = Arrangement.Center,
        ) {
            Column(
                modifier = Modifier.width(420.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TvTextField(
                    label = stringResource(R.string.login_server),
                    value = state.server,
                    onValueChange = onServerChange,
                    placeholder = stringResource(R.string.login_server_hint),
                    keyboardType = KeyboardType.Uri,
                    enabled = !state.busy,
                    modifier = Modifier.focusRequester(serverFocus),
                )
                TvTextField(
                    label = stringResource(R.string.login_email),
                    value = state.email,
                    onValueChange = onEmailChange,
                    keyboardType = KeyboardType.Email,
                    enabled = !state.busy,
                )
                TvTextField(
                    label = stringResource(R.string.login_password),
                    value = state.password,
                    onValueChange = onPasswordChange,
                    keyboardType = KeyboardType.Password,
                    isPassword = true,
                    imeAction = ImeAction.Done,
                    onImeAction = onSignIn,
                    enabled = !state.busy,
                )

                Box(modifier = Modifier.fillMaxWidth().height(32.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.errorRes != null) {
                        Text(
                            text = stringResource(state.errorRes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = ImmichColors.Error,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = onSignIn,
                        enabled = !state.busy,
                        colors = ButtonDefaults.colors(
                            containerColor = ImmichColors.Primary,
                            contentColor = ImmichColors.OnPrimary,
                            focusedContainerColor = ImmichColors.TextPrimary,
                            focusedContentColor = ImmichColors.OnPrimary,
                        ),
                    ) {
                        Text(stringResource(if (state.busy) R.string.login_signing_in else R.string.login_sign_in))
                    }
                    Button(
                        onClick = onTryDemo,
                        enabled = !state.busy,
                        colors = ButtonDefaults.colors(
                            containerColor = ImmichColors.SurfaceVariant,
                            contentColor = ImmichColors.TextPrimary,
                            focusedContainerColor = ImmichColors.TextPrimary,
                            focusedContentColor = ImmichColors.OnPrimary,
                        ),
                    ) {
                        Text(stringResource(R.string.login_try_demo))
                    }
                }
            }
        }
    }
}
