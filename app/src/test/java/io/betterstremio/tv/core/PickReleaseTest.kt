package io.betterstremio.tv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The TV and phone releases share a repo; neither app may ever offer the other's. */
class PickReleaseTest {
    private fun release(tag: String, draft: Boolean = false) = """{"tag_name":"$tag","draft":$draft}"""
    private val list = listOf(release("v0.7.0"), release("phone-v0.9.0"), release("phone-v0.11.0", draft = true), release("phone-v0.10.1"), release("phone-vnext")).joinToString(",", "[", "]")

    @Test
    fun phoneTakesItsNewest() = assertEquals("phone-v0.10.1", Updater.pickRelease(list, "phone-v")?.getString("tag_name"))

    @Test
    fun phoneIgnoresTvReleases() = assertNull(Updater.pickRelease("[${release("v9.0.0")}]", "phone-v"))

    @Test
    fun tvTakesTheLatest() = assertEquals("v0.7.0", Updater.pickRelease(release("v0.7.0"), "v")?.getString("tag_name"))

    @Test
    fun tvIgnoresAPhoneReleaseMarkedLatest() = assertNull(Updater.pickRelease(release("phone-v0.9.0"), "v"))
}
