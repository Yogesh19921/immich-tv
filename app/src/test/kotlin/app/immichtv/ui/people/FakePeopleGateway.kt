package app.immichtv.ui.people

import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.actions.AssetFace
import kotlinx.coroutines.CompletableDeferred
import java.io.IOException
import java.time.LocalDate

/**
 * A [PeopleGateway] over lists in memory. Every call is recorded in [calls]; [failure] makes the calls fail, and [gate]
 * holds them until the test completes it, so that a test can look at what the screen shows while a request is running.
 */
class FakePeopleGateway(
    var people: List<PersonItem> = emptyList(),
    var faces: List<AssetFace> = emptyList(),
    var photoCount: Int = 0,
) : PeopleGateway {
    val calls = mutableListOf<String>()
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null
    var mergeSucceeds = true
    private var failurePrefix: String? = null
    private var created = 0

    /**
     * Fails every call from now on, or only those whose description starts with [prefix] (see [calls]); pass a null
     * [error] to let them succeed again.
     */
    fun failing(error: Exception? = IOException("offline"), prefix: String? = null) {
        failure = error
        failurePrefix = prefix
    }

    private suspend fun enter(call: String) {
        calls += call
        gate?.await()
        val error = failure ?: return
        if (failurePrefix == null || call.startsWith(failurePrefix!!)) throw error
    }

    override suspend fun allPeople(): List<PersonItem> {
        enter("allPeople")
        return people
    }

    override suspend fun person(id: String): PersonItem {
        enter("person $id")
        return people.first { it.id == id }
    }

    override suspend fun photoCount(id: String): Int {
        enter("photoCount $id")
        return photoCount
    }

    override suspend fun rename(id: String, name: String) = enter("rename $id '$name'")

    override suspend fun setFavorite(id: String, favorite: Boolean) = enter("favorite $id $favorite")

    override suspend fun setHidden(id: String, hidden: Boolean) = enter("hidden $id $hidden")

    override suspend fun setBirthDate(id: String, date: LocalDate?) = enter("birthDate $id $date")

    override suspend fun merge(targetId: String, sourceId: String): Boolean {
        enter("merge $sourceId into $targetId")
        return mergeSucceeds
    }

    override suspend fun facesOf(assetId: String): List<AssetFace> {
        enter("faces $assetId")
        return faces
    }

    override suspend fun createPerson(name: String): PersonItem {
        enter("createPerson '$name'")
        return PersonItem(id = "new-${++created}", name = name)
    }

    override suspend fun reassignFace(faceId: String, personId: String) = enter("reassign $faceId to $personId")

    override suspend fun setFeaturePhoto(personId: String, assetId: String) = enter("featurePhoto $personId $assetId")
}

fun person(id: String, name: String = "", favorite: Boolean = false, hidden: Boolean = false, birthDate: LocalDate? = null) =
    PersonItem(id, name, isFavorite = favorite, isHidden = hidden, birthDate = birthDate)
