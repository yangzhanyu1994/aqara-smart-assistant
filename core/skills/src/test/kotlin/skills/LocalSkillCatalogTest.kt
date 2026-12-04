package skills

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LocalSkillCatalogTest {
    private fun document(id: String = "local-skill", body: String = "Text.") =
        "---\nname: $id\nversion: 1.0.0\ndescription: Fixture\n---\n$body".byteInputStream()

    @Test fun strictBoundedUtf8() {
        val catalog = LocalSkillCatalog()
        assertEquals(LocalSkillImportResult.Invalid, catalog.importMarkdown(ByteArray(32 * 1024 + 1).inputStream()))
        assertEquals(LocalSkillImportResult.Invalid, catalog.importMarkdown(byteArrayOf(0xc3.toByte(), 0x28).inputStream()))
        assertEquals(LocalSkillImportResult.Invalid, catalog.importMarkdown("not Markdown metadata".byteInputStream()))
        assertTrue(catalog.entries.isEmpty())
    }

    @Test fun versionsAreNotSilentlyOverwritten() {
        val catalog = assertIs<LocalSkillImportResult.Added>(LocalSkillCatalog().importMarkdown(document())).catalog
        assertEquals("local-skill", catalog.entries.single().id)
        assertEquals("1.0.0", catalog.entries.single().version)
        assertEquals(LocalSkillImportResult.Duplicate, catalog.importMarkdown(document()))
        assertEquals(LocalSkillImportResult.Conflict, catalog.importMarkdown(document(body = "Different.")))
    }

    @Test fun boundedDirectory() {
        val catalog = (1..16).fold(LocalSkillCatalog()) { prior, num ->
            assertIs<LocalSkillImportResult.Added>(prior.importMarkdown(document("skill-$num"))).catalog
        }
        assertEquals(LocalSkillImportResult.Full, catalog.importMarkdown(document("another")))
        assertEquals(16, catalog.entries.size)
    }
}
