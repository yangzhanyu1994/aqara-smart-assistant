package mcp

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Synthetic catalog projections only, with no network or user data. */
class AqaraLightCatalogBindingTest {
    private val houseA = AqaraCatalogHome(AqaraCatalogId("home-a"), "Home A")
    private val houseB = AqaraCatalogHome(AqaraCatalogId("home-b"), "Home B")
    private val room = AqaraCatalogRoom(AqaraCatalogId("room-a"), "Bedroom")
    private val light = AqaraCatalogLight(AqaraCatalogId("light-a"), "Fixture", "Fixture light", room)
    private val homes = setOf(houseA.id, houseB.id)

    @Test fun reorderedAccountsDoNotChangeAnExactBinding() {
        val current = AqaraCatalogSnapshot(listOf(houseB, houseA), listOf(room), listOf(light.copy()))
        assertTrue(current.stillContainsLight(homes, light))
    }

    @Test fun doesNotAcceptNewHouseholdScopeOrEmptyEvidence() {
        val current = AqaraCatalogSnapshot(listOf(houseA), listOf(room), listOf(light))
        assertFalse(current.stillContainsLight(homes, light))
        assertFalse(current.stillContainsLight(emptySet(), light))
    }

    @Test fun sameLabelsDoNotCoverRoomIdDriftOrDuplicateEndpoints() {
        val anotherRoom = room.copy(id = AqaraCatalogId("room-b"))
        val changedRoom = light.copy(room = anotherRoom)
        val duplicate = light.copy(id = AqaraCatalogId("light-b"))
        assertFalse(AqaraCatalogSnapshot(listOf(houseA, houseB), listOf(anotherRoom), listOf(changedRoom))
            .stillContainsLight(homes, light))
        assertFalse(AqaraCatalogSnapshot(listOf(houseA, houseB), listOf(room), listOf(light, duplicate))
            .stillContainsLight(homes, light))
    }

    @Test fun rejectsMissingRoomAndSingleSameLabelDifferentEndpoint() {
        val replaced = light.copy(id = AqaraCatalogId("light-b"))
        val homes = listOf(houseA, houseB)
        val scope = homes.map { it.id }.toSet()
        assertFalse(AqaraCatalogSnapshot(homes, listOf(room), listOf(light.copy(room = null)))
            .stillContainsLight(scope, light.copy(room = null)))
        assertFalse(AqaraCatalogSnapshot(homes, listOf(room), listOf(replaced))
            .stillContainsLight(scope, light))
    }
}
