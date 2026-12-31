package dev.yuyuyuyuyu.updatecomposemultiplatform

import java.math.BigInteger

val updateTypes = listOf("major", "minor", "patch")
private val prereleaseWords =
    setOf("alpha", "beta", "rc", "cr", "m", "milestone", "dev", "eap", "ea", "preview", "pre", "snapshot")
private val wordOrder = listOf("dev", "", "rc", "snapshot", "final", "ga", "release", "sp")
private val versionParts = Regex("""\d+|[^\d.\-_+]+""")

class Version(
    private val text: String,
) : Comparable<Version> {
    private val parts: List<String> = versionParts.findAll(text).map { it.value }.toList()
    private val base: List<BigInteger> = parts.takeWhile(::isNumber).map(::BigInteger)
    private val flavor: List<String> = parts.filterNot { isNumber(part = it) || isPrerelease(part = it) }.map(String::lowercase)

    val isStable: Boolean = parts.none(::isPrerelease)

    fun newest(
        candidates: Collection<Version>,
        allowsPrereleases: Boolean,
    ): Version = (listOf(this) + candidates.filter { accepts(candidate = it, allowsPrereleases = allowsPrereleases) }).max()

    fun updateType(to: Version): String {
        val (major, minor) = majorAndMinor()
        val (newMajor, newMinor) = to.majorAndMinor()
        return when {
            newMajor != major -> "major"
            newMinor != minor -> "minor"
            else -> "patch"
        }
    }

    override fun compareTo(other: Version): Int {
        val shorter = minOf(parts.size, other.parts.size)
        val extra = parts.getOrNull(shorter) ?: other.parts.getOrNull(shorter)
        val lengthOrder =
            when {
                extra == null -> 0
                (parts.size > other.parts.size) == isNumber(part = extra) -> 1
                else -> -1
            }
        return parts
            .zip(other.parts)
            .map { (mine, theirs) -> compareParts(mine = mine, theirs = theirs) }
            .firstOrNull { it != 0 }
            ?: lengthOrder
    }

    override fun equals(other: Any?): Boolean = other is Version && other.text == text

    override fun hashCode(): Int = text.hashCode()

    override fun toString(): String = text

    private fun accepts(
        candidate: Version,
        allowsPrereleases: Boolean,
    ): Boolean = candidate.flavor == flavor && (allowsPrereleases || candidate.isStable || (!isStable && candidate.base == base))

    private fun majorAndMinor(): List<BigInteger> = (base + listOf(BigInteger.ZERO, BigInteger.ZERO)).take(2)
}

private fun compareParts(
    mine: String,
    theirs: String,
): Int =
    when {
        isNumber(part = mine) && isNumber(part = theirs) -> BigInteger(mine).compareTo(BigInteger(theirs))
        isNumber(part = mine) -> 1
        isNumber(part = theirs) -> -1
        else -> compareValuesBy(mine, theirs, ::wordRank, String::lowercase)
    }

private fun wordRank(word: String): Int = wordOrder.indexOf(word.lowercase()).let { if (it < 0) 1 else it }

private fun isNumber(part: String): Boolean = part.first().isDigit()

private fun isPrerelease(part: String): Boolean = !isNumber(part = part) && part.lowercase() in prereleaseWords
