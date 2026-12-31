package eu.kanade.tachiyomi.ui.download

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class DownloadQueueOrderingTest {

    private val queue = listOf("a", "b", "c", "d")

    @Test
    fun `move up swaps with the previous row`() {
        queue.moved(2, QueueMove.UP) shouldBe listOf("a", "c", "b", "d")
    }

    @Test
    fun `move down swaps with the next row`() {
        queue.moved(1, QueueMove.DOWN) shouldBe listOf("a", "c", "b", "d")
    }

    @Test
    fun `move to top and bottom`() {
        queue.moved(2, QueueMove.TOP) shouldBe listOf("c", "a", "b", "d")
        queue.moved(1, QueueMove.BOTTOM) shouldBe listOf("a", "c", "d", "b")
    }

    @Test
    fun `moving past either end leaves the list unchanged`() {
        queue.moved(0, QueueMove.UP) shouldBe queue
        queue.moved(3, QueueMove.DOWN) shouldBe queue
    }

    @Test
    fun `invalid index leaves the list unchanged`() {
        queue.moved(-1, QueueMove.TOP) shouldBe queue
        queue.moved(4, QueueMove.TOP) shouldBe queue
    }

    @Test
    fun `moved to edge keeps the relative order of both parts`() {
        val numbers = listOf(1, 2, 3, 4, 5)
        numbers.movedToEdge(toTop = true) { it % 2 == 0 } shouldBe listOf(2, 4, 1, 3, 5)
        numbers.movedToEdge(toTop = false) { it % 2 == 0 } shouldBe listOf(1, 3, 5, 2, 4)
    }

    @Test
    fun `groups follow the order keys first appear in the queue`() {
        val rows = listOf("b1", "a1", "b2", "c1", "a2")

        groupInQueueOrder(rows) { it.first() } shouldBe listOf(
            'b' to listOf("b1", "b2"),
            'a' to listOf("a1", "a2"),
            'c' to listOf("c1"),
        )
    }
}
