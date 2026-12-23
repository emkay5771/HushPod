package app.hushpod.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppIconCatalogTest {

    @Test
    fun `catalog contains all 17 unique icons with unique aliases`() {
        val all = AppIconCatalog.all
        assertEquals(17, all.size)
        assertEquals(all.size, all.map { it.id }.toSet().size)
        assertEquals(all.size, all.map { it.snakeId }.toSet().size)
        assertEquals(all.size, all.map { it.aliasName }.toSet().size)
        assertEquals(all.size, all.map { it.name }.toSet().size)
    }

    @Test
    fun `only default and soft mint are free and remaining 15 are pro`() {
        val free = AppIconCatalog.all.filter { !it.isPro }
        val pro = AppIconCatalog.all.filter { it.isPro }
        assertEquals(listOf("teal-dark", "mint-light"), free.map { it.id })
        assertEquals(15, pro.size)
    }

    @Test
    fun `findById falls back to default icon for unknown id`() {
        assertEquals(AppIconCatalog.defaultIcon, AppIconCatalog.findById("non-existent"))
        assertTrue(AppIconCatalog.defaultIcon.aliasName == ".Default")
    }
}
