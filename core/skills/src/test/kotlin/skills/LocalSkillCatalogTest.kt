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

    @Test fun unversionedMultilineHeaderRemainsPreviewOnly() {
        val input = "---\nname: vendor-example\ndescription: \"Long metadata.\n" +
            "Example: \\\"Read device status\\\". " + "Ab ".repeat(470) + "\"\n---\nNo permissions."
        val catalog = assertIs<LocalSkillImportResult.Added>(
            LocalSkillCatalog().importMarkdown(input.byteInputStream()),
        ).catalog
        assertEquals("vendor-example", catalog.entries.single().id)
        assertEquals(null, catalog.entries.single().version)
        assertEquals(LocalSkillImportResult.Duplicate, catalog.importMarkdown(input.byteInputStream()))
        kotlin.test.assertFailsWith<InvalidSkill> { SkillImport.parse(input) }
    }

    @Test fun unsafeMetadataDoesNotBecomeAnEntry() {
        val catalog = LocalSkillCatalog()
        for (header in listOf(
            "name: sample\ndescription: *alias", "name: sample\ndescription: &anchor text",
            "name: sample\ndescription: !!str stuff", "name: sample\ndescription: Something\nname: other",
            "name: sample\ndescription: \"unterminated", "name: sample\ndescription: \"x\" text",
            "name: sample\ndescription: simple\nallowed-tools: shell",
            "name: sample\ndescription: \"" + "x".repeat(4200) + "\"",
        )) assertEquals(LocalSkillImportResult.Invalid, catalog.importMarkdown("---\n$header\n---".byteInputStream()))
    }

    @Test fun boundedDirectory() {
        val catalog = (1..16).fold(LocalSkillCatalog()) { prior, num ->
            assertIs<LocalSkillImportResult.Added>(prior.importMarkdown(document("skill-$num"))).catalog
        }
        assertEquals(LocalSkillImportResult.Full, catalog.importMarkdown(document("another")))
        assertEquals(16, catalog.entries.size)
    }
}
