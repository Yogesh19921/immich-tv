package app.immichtv.ui.albums

import app.immichtv.ui.common.Load
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActivityModelTest {
    private val scope = TestScope(UnconfinedTestDispatcher())
    private val gateway = FakeGateway()

    private fun album() = ActivityModel(scope, gateway, "alb", assetId = null)

    private fun photo(assetId: String = "photo-1") = ActivityModel(scope, gateway, "alb", assetId)

    private val ActivityModel.view get() = (state.value.view as Load.Loaded).value

    @Test
    fun theAlbumShowsAllCommentsOldestFirstAndOnlyTheLikesOfTheAlbumItself() {
        gateway.activity += listOf(
            comment("c1", ALEX, "first"),
            comment("c2", SAM, "on a photo", assetId = "photo-1"),
            like("l1", ALEX),
            like("l2", SAM, assetId = "photo-1"),
            like("l3", ME),
            comment("c3", ME, "last"),
        )

        val view = album().view

        assertEquals(listOf("c1", "c2", "c3"), view.comments.map { it.id })
        assertEquals(2, view.likeCount)
        assertTrue(view.likedByMe)
        assertEquals(listOf(null, "alex-id"), view.likers)
    }

    @Test
    fun aPhotoCountsEveryLikeTheServerReturnsForIt() {
        gateway.activity += listOf(
            like("l1", ALEX, assetId = "photo-1"),
            comment("c1", SAM, "nice", assetId = "photo-1"),
            comment("c2", SAM, "other photo", assetId = "photo-2"),
            like("l2", SAM, assetId = "photo-2"),
        )

        val view = photo("photo-1").view

        assertEquals(listOf("c1"), view.comments.map { it.id })
        assertEquals(1, view.likeCount)
        assertFalse(view.likedByMe)
        assertEquals(listOf("activities(alb|photo-1)"), gateway.calls)
    }

    @Test
    fun aFailedLoadCanBeRetried() {
        gateway.failing += "activities"
        val model = album()
        assertEquals(Load.Failed, model.state.value.view)

        gateway.failing.clear()
        model.load()

        assertTrue(model.state.value.view is Load.Loaded)
    }

    @Test
    fun aHugeThreadIsCappedToTheNewestComments() {
        gateway.activity += (1..ActivityView.MAX_COMMENTS + 20).map { comment("c$it") }

        val comments = album().view.comments

        assertEquals(ActivityView.MAX_COMMENTS, comments.size)
        assertEquals("c${ActivityView.MAX_COMMENTS + 20}", comments.last().id)
    }

    // ---- Comments --------------------------------------------------------------------------

    @Test
    fun postingAddsTheCommentAtTheEndAndClearsTheDraft() {
        gateway.activity += comment("c1", ALEX, "hello")
        val model = album()
        model.setDraft("  Great trip!  ")

        model.post()

        assertEquals(listOf("hello", "Great trip!"), model.view.comments.map { it.comment })
        assertEquals("", model.state.value.draft)
        assertFalse(model.state.value.posting)
        assertTrue(gateway.calls.contains("addComment(alb|null|Great trip!)"))
    }

    @Test
    fun postingOnAPhotoSendsThePhotoId() {
        val model = photo("photo-7")
        model.setDraft("Lovely")

        model.post()

        assertTrue(gateway.calls.contains("addComment(alb|photo-7|Lovely)"))
    }

    @Test
    fun aBlankDraftIsNotPosted() {
        val model = album()
        model.setDraft("   ")

        model.post()

        assertTrue(gateway.calls.none { it.startsWith("addComment") })
    }

    @Test
    fun aFailedCommentKeepsTheTextSoItCanBeSentAgain() {
        val model = album()
        gateway.failing += "addComment"
        model.setDraft("Hello")

        model.post()

        assertEquals(ActivityProblem.COMMENT_FAILED, model.state.value.problem)
        assertEquals("Hello", model.state.value.draft)
        assertFalse(model.state.value.posting)

        gateway.failing.clear()
        model.post()

        assertNull(model.state.value.problem)
        assertEquals(listOf("Hello"), model.view.comments.map { it.comment })
    }

    @Test
    fun textTypedWhileTheCommentIsOnItsWayIsKept() {
        val model = album()
        model.setDraft("First")
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        model.post()
        model.setDraft("Second")
        held.complete(Unit)

        assertEquals("Second", model.state.value.draft)
    }

    // ---- Likes -----------------------------------------------------------------------------

    @Test
    fun likingShowsAtOnceAndTheServersEntryReplacesThePlaceholder() {
        gateway.activity += like("l1", ALEX)
        val model = album()
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        model.toggleLike()

        assertTrue("liked before the server answered", model.view.likedByMe)
        assertEquals(2, model.view.likeCount)
        held.complete(Unit)
        assertEquals(2, model.view.likeCount)
        assertTrue(model.view.items.none { it.id == "pending-like" })
        assertTrue(gateway.calls.contains("setLike(alb|null|true)"))
    }

    @Test
    fun likingAgainTakesTheLikeBack() {
        gateway.activity += like("l1", ME)
        val model = album()

        model.toggleLike()

        assertFalse(model.view.likedByMe)
        assertEquals(0, model.view.likeCount)
        assertTrue(gateway.calls.contains("setLike(alb|null|false)"))
    }

    @Test
    fun aRefusedLikeIsTakenBackAndReported() {
        gateway.activity += like("l1", ALEX)
        val model = album()
        gateway.failing += "setLike"

        model.toggleLike()

        assertFalse(model.view.likedByMe)
        assertEquals(1, model.view.likeCount)
        assertEquals(ActivityProblem.LIKE_FAILED, model.state.value.problem)
    }

    @Test
    fun aSecondTapWhileTheLikeIsOnItsWayIsIgnored() {
        val model = album()
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        model.toggleLike()
        model.toggleLike()
        held.complete(Unit)

        assertEquals(1, gateway.calls.count { it.startsWith("setLike") })
        assertTrue(model.view.likedByMe)
    }

    @Test
    fun photoLikesAreIndependentOfTheAlbumLike() {
        val model = photo("photo-1")

        model.toggleLike()

        assertTrue(gateway.calls.contains("setLike(alb|photo-1|true)"))
        assertTrue(model.view.likedByMe)
    }

    // ---- Deleting --------------------------------------------------------------------------

    @Test
    fun deletingACommentRemovesItAtOnce() {
        gateway.activity += listOf(comment("c1", ME), comment("c2", ALEX))
        val model = album()
        val held = CompletableDeferred<Unit>().also { gateway.gate = it }

        model.delete("c1")

        assertEquals(listOf("c2"), model.view.comments.map { it.id })
        held.complete(Unit)
        assertEquals(listOf("c2"), gateway.activity.map { it.id })
    }

    @Test
    fun aRefusedDeleteBringsTheCommentBack() {
        gateway.activity += comment("c1", ME)
        val model = album()
        gateway.failing += "deleteActivity"

        model.delete("c1")

        assertEquals(listOf("c1"), model.view.comments.map { it.id })
        assertEquals(ActivityProblem.DELETE_FAILED, model.state.value.problem)
    }
}
