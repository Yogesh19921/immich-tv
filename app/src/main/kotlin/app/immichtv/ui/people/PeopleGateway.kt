package app.immichtv.ui.people

import app.immichtv.core.data.ImmichRepository
import app.immichtv.core.data.PersonItem
import app.immichtv.core.data.actions.AssetFace
import app.immichtv.core.data.actions.ImmichActions
import java.time.LocalDate

/** The server calls the people screens make, in the app's own terms. Small on purpose so that tests can fake them. */
interface PeopleGateway {
    /** Everybody, hidden people included, favorites first and the most photographed after them. */
    suspend fun allPeople(): List<PersonItem>

    suspend fun person(id: String): PersonItem

    /** How many photos and videos show the person. */
    suspend fun photoCount(id: String): Int

    suspend fun rename(id: String, name: String)

    suspend fun setFavorite(id: String, favorite: Boolean)

    suspend fun setHidden(id: String, hidden: Boolean)

    suspend fun setBirthDate(id: String, date: LocalDate?)

    /** Merges [sourceId] into [targetId]; false when the server refused. */
    suspend fun merge(targetId: String, sourceId: String): Boolean

    suspend fun facesOf(assetId: String): List<AssetFace>

    suspend fun createPerson(name: String): PersonItem

    suspend fun reassignFace(faceId: String, personId: String)

    suspend fun setFeaturePhoto(personId: String, assetId: String)
}

/** [PeopleGateway] over the signed-in server. */
class ImmichPeopleGateway(
    private val repository: ImmichRepository,
    private val actions: ImmichActions,
) : PeopleGateway {
    override suspend fun allPeople(): List<PersonItem> = repository.allPeople(withHidden = true)

    override suspend fun person(id: String): PersonItem = repository.person(id)

    override suspend fun photoCount(id: String): Int = repository.personPhotoCount(id)

    override suspend fun rename(id: String, name: String) = actions.renamePerson(id, name)

    override suspend fun setFavorite(id: String, favorite: Boolean) = actions.setPersonFavorite(id, favorite)

    override suspend fun setHidden(id: String, hidden: Boolean) = actions.setPersonHidden(id, hidden)

    override suspend fun setBirthDate(id: String, date: LocalDate?) = actions.setPersonBirthDate(id, date)

    override suspend fun merge(targetId: String, sourceId: String): Boolean =
        actions.mergePeople(targetId, listOf(sourceId)).allSucceeded

    override suspend fun facesOf(assetId: String): List<AssetFace> = actions.facesOfAsset(assetId)

    override suspend fun createPerson(name: String): PersonItem = actions.createPerson(name)

    override suspend fun reassignFace(faceId: String, personId: String) = actions.reassignFace(faceId, personId)

    override suspend fun setFeaturePhoto(personId: String, assetId: String) = actions.setPersonFeaturePhoto(personId, assetId)
}
