package dev.knotkt.design.m3

import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorPath
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import kotlin.test.Test

class KnotDesignSystemTest {

    @Test
    fun `back stack pushes pops guards duplicates switches root and deep links`() {
        val stack = KnotNavBackStack<String>("plaza")

        stack.current shouldBe "plaza"
        stack.canPop shouldBe false
        stack.entries.shouldContainExactly("plaza")

        // Duplicate consecutive push ignored
        stack.push("plaza")
        stack.entries.shouldContainExactly("plaza")

        // Normal push & pop
        stack.push("post:1")
        stack.push("post:1")
        stack.push("post:2")
        stack.canPop shouldBe true
        stack.current shouldBe "post:2"
        stack.entries.shouldContainExactly("plaza", "post:1", "post:2")

        stack.pop() shouldBe true
        stack.current shouldBe "post:1"
        stack.pop() shouldBe true
        stack.current shouldBe "plaza"
        stack.pop() shouldBe false
        stack.canPop shouldBe false

        // Switch root clears sub-stack
        stack.push("post:9")
        stack.switchRoot("chat")
        stack.entries.shouldContainExactly("chat")

        // Deep link switches root tab and pushes detail atomically
        stack.navigateDeepLink(rootTab = "bell", detailKey = "thread:42")
        stack.entries.shouldContainExactly("bell", "thread:42")
        stack.current shouldBe "thread:42"
        stack.canPop shouldBe true

        // Deep link where detail equals root keeps single entry
        stack.navigateDeepLink(rootTab = "person", detailKey = "person")
        stack.entries.shouldContainExactly("person")
    }

    @Test
    fun `all color seeds provide orthogonal light and dark contrast invariants`() {
        KnotColorSeed.entries.forEach { seed ->
            listOf(false, true).forEach { darkTheme ->
                val scheme = knotColorSchemeFor(seed = seed, darkTheme = darkTheme)
                scheme.primary shouldNotBe scheme.surface
                scheme.onSurface shouldNotBe scheme.surface
                scheme.onPrimary shouldNotBe scheme.primary
                scheme.surfaceContainerLow shouldNotBe scheme.primary
            }
        }
        KnotColorSeed.entries shouldHaveSize 3
    }

    @Test
    fun `all KnotIcons build non-empty vector path geometry`() {
        val icons = listOf(
            KnotIcons.PlazaFilled,
            KnotIcons.PlazaOutlined,
            KnotIcons.ChatFilled,
            KnotIcons.ChatOutlined,
            KnotIcons.BellFilled,
            KnotIcons.BellOutlined,
            KnotIcons.PersonFilled,
            KnotIcons.PersonOutlined,
            KnotIcons.Search,
            KnotIcons.Add,
            KnotIcons.HeartFilled,
            KnotIcons.HeartOutlined,
            KnotIcons.Comment,
            KnotIcons.MoreHoriz,
            KnotIcons.ArrowBack,
            KnotIcons.Send,
            KnotIcons.Mic,
            KnotIcons.Image,
            KnotIcons.Play,
            KnotIcons.Shield,
            KnotIcons.Pin,
            KnotIcons.Camera,
            KnotIcons.Close,
        )

        icons.forEach { vector ->
            val pathCount = countPaths(vector.root)
            (pathCount > 0) shouldBe true
        }
    }

    private fun countPaths(group: VectorGroup): Int {
        var count = 0
        for (i in 0 until group.size) {
            when (val node = group[i]) {
                is VectorPath -> if (node.pathData.isNotEmpty()) count++
                is VectorGroup -> count += countPaths(node)
            }
        }
        return count
    }
}
