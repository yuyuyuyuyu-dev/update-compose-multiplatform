package dev.yuyuyuyuyu.updatecomposemultiplatform

import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

private val gitHubRepository = Regex("""github\.com[/:]([\w.-]+)/([\w.-]+?)(?:\.git)?/?""")

class ReleaseNotes(
    private val mavenRepositories: MavenRepositories,
    private val github: GitHub,
) {
    private val releaseUrls = mutableMapOf<Pair<String, Version>, String?>()

    fun urls(changes: List<Change>): Map<Change, String> =
        changes
            .mapNotNull { change ->
                val sourceRepository =
                    change.slot.modules.firstNotNullOfOrNull { sourceRepository(module = it, version = change.to) }
                sourceRepository?.let { releaseUrl(sourceRepository = it, version = change.to) }?.let { change to it }
            }
            .toMap()

    private fun releaseUrl(
        sourceRepository: String,
        version: Version,
    ): String? {
        val key = sourceRepository to version
        if (key !in releaseUrls) {
            releaseUrls[key] =
                listOf("v$version", "$version").firstNotNullOfOrNull { tag ->
                    github.releaseUrl(sourceRepository = sourceRepository, tag = tag)
                }
        }
        return releaseUrls.getValue(key)
    }

    private fun sourceRepository(
        module: Module,
        version: Version,
    ): String? {
        val pom = mavenRepositories.pom(module = module, version = version)?.let(::parsed)
        return if (module.isPlugin) {
            pom
                ?.let(::pluginImplementation)
                ?.let { sourceRepository(module = it, version = version) }
        } else {
            pom
                ?.text(path = listOf("scm", "url"))
                ?.let { gitHubRepository.matchEntire(it.substringAfter("://")) }
                ?.destructured
                ?.let { (owner, name) -> "$owner/$name" }
        }
    }
}

private fun pluginImplementation(markerPom: Element): Module? {
    val implementation = markerPom.child(path = listOf("dependencies", "dependency"))
    val group = implementation?.text(path = listOf("groupId"))
    val name = implementation?.text(path = listOf("artifactId"))
    return if (group == null || name == null) null else Module(coordinates = "$group:$name", isPlugin = false)
}

private fun parsed(pom: String): Element? =
    runCatching {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.isXIncludeAware = false
        factory.isExpandEntityReferences = false
        val document: Document = factory.newDocumentBuilder().parse(ByteArrayInputStream(pom.toByteArray()))
        document.documentElement
    }.getOrNull()

private fun Element.text(path: List<String>): String? = child(path = path)?.textContent?.trim()

private fun Element.child(path: List<String>): Element? =
    path.fold(this as Element?) { parent, name ->
        parent?.let { element ->
            (0 until element.childNodes.length)
                .map { element.childNodes.item(it) }
                .filterIsInstance<Element>()
                .firstOrNull { it.localName == name || it.tagName == name }
        }
    }
