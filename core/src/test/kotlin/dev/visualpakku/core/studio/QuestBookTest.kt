package dev.visualpakku.core.studio

import dev.visualpakku.core.studio.ftbquests.QuestBook
import dev.visualpakku.core.studio.snbt.*
import kotlin.test.*

/** Hand-written in FTB Library's own style (tabs, no commas, inline item compounds, [{ … }] lists). */
class QuestBookTest {
    private val dir = QuestBook.DIR
    private val chapter = """
{
	default_hide_dependency_lines: false
	default_quest_shape: ""
	filename: "getting_started"
	group: ""
	icon: {
		id: "minecraft:oak_sapling"
	}
	id: "511D73FD41D418AB"
	order_index: 0
	quest_links: [ ]
	quests: [
		{
			id: "29B8A7C58BE20CB8"
			rewards: [{
				exclude_from_claim_all: true
				id: "51CE435D9A223890"
				table_id: 1364204035969326404L
				type: "random"
			}]
			tasks: [{
				id: "5D7A066E3367274B"
				item: { components: { "mod:breed": "aether" }, count: 1, id: "minecraft:oak_log" }
				type: "item"
			}]
			x: -3.5d
			y: -1.5d
		}
		{
			dependencies: ["29B8A7C58BE20CB8"]
			id: "00989B14B024EF72"
			tasks: [{
				id: "464FEEAA6E68652D"
				item: "minecraft:crafting_table"
				type: "item"
			}]
			x: -2.0d
			y: -3.0d
		}
	]
}
""".trimStart()
    private val lang = """
{
	chapter.511D73FD41D418AB.title: " &aGetting Started"
	quest.00989B14B024EF72.title: "Make a &6Crafting Table"
	quest.29B8A7C58BE20CB8.quest_subtitle: "Punch a tree."
	quest.29B8A7C58BE20CB8.title: "Wood"
}
""".trimStart()
    private val data = "{\n\tgrid_scale: 0.5d\n\tversion: 13\n}\n"
    private val files = mapOf("$dir/data.snbt" to data, "$dir/chapters/getting_started.snbt" to chapter, "$dir/lang/en_us.snbt" to lang)
    private fun book(f: Map<String, String> = files) = QuestBook.read(f.keys.toList()) { f[it] }!!

    @Test fun `parses FTB SNBT - typed numbers, quoted keys, inline compounds`() {
        val root = Snbt.parse(chapter) as SCompound
        val q = root.list("quests")!!.items[0] as SCompound
        assertEquals(-3.5, q.number("x")); assertEquals('d', (q["x"] as SNumber).suffix)
        val reward = (q.list("rewards")!!.items[0] as SCompound)["table_id"] as SNumber
        assertEquals("1364204035969326404L", reward.raw)
        val item = ((q.list("tasks")!!.items[0] as SCompound)["item"] as SCompound)
        assertEquals("aether", item.compound("components")!!.string("mod:breed"))
        assertEquals(chapter.substring(root.start, root.end), chapter.trimEnd())
    }

    @Test fun `reads chapters, quests, titles from the lang file, dependencies, tasks`() {
        val b = book()
        val c = b.chapters.single()
        assertEquals("Getting Started", c.label)
        val (wood, table) = c.quests
        assertEquals("Wood", wood.title); assertEquals("Punch a tree.", wood.subtitle)
        assertEquals("minecraft:oak_log", wood.tasks.single().item)
        assertEquals("minecraft:crafting_table", table.tasks.single().item)
        assertEquals(listOf(wood.id), table.dependencies)
        assertEquals(-2.0 to -3.0, table.x to table.y)
    }

    @Test fun `moving a quest changes its two coordinates and nothing else`() {
        val out = book().move("00989B14B024EF72", 1.5, 0.0)
        assertEquals(chapter.replace("\t\t\tx: -2.0d\n\t\t\ty: -3.0d", "\t\t\tx: 1.5d\n\t\t\ty: 0.0d"), out.values.single())
    }

    @Test fun `titles go to the lang file, new keys in sorted place`() {
        val out = book().setText("00989B14B024EF72", "Crafting!", "Your first table")
        assertEquals(setOf("$dir/lang/en_us.snbt"), out.keys)
        // sorted like FTB writes them: "…quest_subtitle" before "…title"
        assertEquals(lang.replace("\tquest.00989B14B024EF72.title: \"Make a &6Crafting Table\"",
            "\tquest.00989B14B024EF72.quest_subtitle: \"Your first table\"\n\tquest.00989B14B024EF72.title: \"Crafting!\""), out.values.single())
    }

    @Test fun `without a lang file, titles go on the quest`() {
        val inline = files - "$dir/lang/en_us.snbt"
        val out = book(inline).setText("29B8A7C58BE20CB8", "Wood", "")
        val text = out.getValue("$dir/chapters/getting_started.snbt")
        assertTrue("\t\t\tid: \"29B8A7C58BE20CB8\"\n\t\t\trewards" in text)
        assertTrue("\t\t\ttasks: [{" in text && "\t\t\ttitle: \"Wood\"\n\t\t\tx: -3.5d" in text, text)
        assertEquals("Wood", book(inline + out).quest("29B8A7C58BE20CB8")!!.title)
    }

    @Test fun `dependencies are added and removed`() {
        val b = book()
        val added = b.setDependency("29B8A7C58BE20CB8", "00989B14B024EF72", add = true).values.single()
        assertTrue("\t\t{\n\t\t\tdependencies: [\"00989B14B024EF72\"]\n\t\t\tid: \"29B8A7C58BE20CB8\"" in added, added)
        val removed = b.setDependency("00989B14B024EF72", "29B8A7C58BE20CB8", add = false).values.single()
        assertEquals(chapter.replace("\t\t\tdependencies: [\"29B8A7C58BE20CB8\"]\n", ""), removed)
    }

    @Test fun `a new quest - FTB style, fresh ids, title in the lang file`() {
        val b = book()
        val (id, out) = b.addQuest("511D73FD41D418AB", 0.0, 2.0, "Stone Age", "minecraft:cobblestone", 8, random = java.util.Random(1))
        assertTrue(Regex("[0-9A-F]{16}").matches(id)); assertTrue(id !in b.allIds)
        val after = book(files + out)
        val q = after.quest(id)!!
        assertEquals("Stone Age", q.title); assertEquals("minecraft:cobblestone", q.tasks.single().item); assertEquals(8L, q.tasks.single().count)
        assertEquals(0.0 to 2.0, q.x to q.y)
        // the existing quests are untouched, text and all
        val text = out.getValue("$dir/chapters/getting_started.snbt")
        assertTrue(text.startsWith(chapter.substringBefore("\t]\n}")), text)
        assertTrue("\t\t{\n\t\t\tid: \"$id\"\n\t\t\ttasks: [{\n\t\t\t\tid: \"" in text, text)
    }

    @Test fun `deleting a quest takes it out of dependencies and the lang file`() {
        val out = book().deleteQuest("29B8A7C58BE20CB8")
        val after = book(files + out)
        assertNull(after.quest("29B8A7C58BE20CB8"))
        assertEquals(emptyList(), after.quest("00989B14B024EF72")!!.dependencies)
        assertFalse("29B8A7C58BE20CB8" in out.getValue("$dir/lang/en_us.snbt"))
    }

    @Test fun `new ids - 16 hex digits, never taken`() {
        val taken = setOf("0000000000000001")
        repeat(100) { val id = QuestBook.newId(taken); assertTrue(Regex("[0-9A-F]{16}").matches(id) && id !in taken) }
    }
}
