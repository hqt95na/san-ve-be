package vn.sanve.be.core

import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

object FixtureLoader {
    private val bounds = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

    fun load(name: String): List<UiNode> {
        val document = checkNotNull(javaClass.getResourceAsStream("/$name")) { "Thiếu fixture $name" }
            .use { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it) }
        val elements = document.getElementsByTagName("node")
        return (0 until elements.length).map { (elements.item(it) as Element).toUiNode() }
    }

    private fun Element.toUiNode(): UiNode {
        val (left, top, right, bottom) = bounds.matchEntire(getAttribute("bounds"))!!.destructured
        return UiNode(
            label = getAttribute("text").ifEmpty { getAttribute("content-desc") },
            scrollable = getAttribute("scrollable") == "true",
            left = left.toInt(),
            top = top.toInt(),
            right = right.toInt(),
            bottom = bottom.toInt(),
        )
    }
}

fun node(label: String) = UiNode(label, scrollable = false, left = 0, top = 0, right = 100, bottom = 100)
