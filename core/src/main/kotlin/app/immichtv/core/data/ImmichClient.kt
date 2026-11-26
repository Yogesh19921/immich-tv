package app.immichtv.core.data

import app.immichtv.core.api.ImmichApiFactory
import app.immichtv.core.api.generated.ImmichApi
import app.immichtv.core.data.actions.ImmichActions
import app.immichtv.core.media.MediaUrls
import app.immichtv.core.session.Session
import okhttp3.OkHttpClient

/** Everything needed to talk to the signed-in server; recreated whenever the session changes. */
class ImmichClient(val session: Session, val okHttp: OkHttpClient) {
    val api: ImmichApi = ImmichApiFactory.create(session.apiBaseUrl, okHttp)
    val media = MediaUrls(session.apiBaseUrl)
    val repository = ImmichRepository(api)

    /** Everything that changes data on the server (favorite, archive, trash, albums, sharing, ...). */
    val actions = ImmichActions(api, session.serverUrl, currentUserId = session.userId)
}
