package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaIntersectionType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty

class TypeEncodedName(config: Config) :
    Rule(config, "A name says what a value is for, not what type it has."),
    RequiresAnalysisApi {
    private val additionalPrefixes: List<Affix> by config(emptyList<String>()) { it.map(::affix) }
    private val additionalSuffixes: List<Affix> by config(emptyList<String>()) { it.map(::affix) }

    override fun visitNamedDeclaration(declaration: KtNamedDeclaration) {
        super.visitNamedDeclaration(declaration)
        if (declaration !is KtProperty && declaration !is KtParameter && declaration !is KtDestructuringDeclarationEntry) return
        val name = declaration.name ?: return
        val words = wordsOf(name)
        val claims = (defaultPrefixes + additionalPrefixes).filter { words.size > it.words.size && words.take(it.words.size) == it.words } +
            (defaultSuffixes + additionalSuffixes).filter { words.size > it.words.size && words.takeLast(it.words.size) == it.words }
        if (!name.startsWith("m_") && (claims.isEmpty() || !analyze(declaration) { confirms(claims, declaration.returnType) })) return
        report(Finding(Entity.from(declaration), "`$name` spells its type; name it for what it holds"))
    }

    private fun KaSession.confirms(claims: List<Affix>, type: KaType): Boolean {
        val resolved = normalized(type)
        val types = (resolved as? KaIntersectionType)?.conjuncts?.map { normalized(it) } ?: listOf(resolved)
        return claims.any { claim -> types.any { claim.describes(this, it) } }
    }
}

private class Affix(val words: List<String>, val describes: KaSession.(KaType) -> Boolean)

private val wordBoundary = Regex("""_|(?<=\P{Lu})(?=\p{Lu})|(?<=\p{Lu})(?=\p{Lu}\p{Ll})""")

private val affixFormat = Regex("""(?U)\p{L}\w*(=\w+(\.\w+)+)?""")

private val defaultPrefixes = listOf("lst=kotlin.collections.List", "str=kotlin.String").map(::affix)

private val defaultSuffixes = listOf(
    "list=kotlin.collections.List",
    "map=kotlin.collections.Map",
    "set=kotlin.collections.Set",
    "str=kotlin.String",
    "string=kotlin.String",
    "opt=java.util.Optional",
).map(::affix) + Affix(listOf("opt")) { it.isMarkedNullable } + Affix(listOf("array")) { it.arrayElementType != null }

private fun wordsOf(name: String): List<String> = name.split(wordBoundary).filter(String::isNotEmpty).map(String::lowercase)

private fun affix(entry: String): Affix {
    require(entry.matches(affixFormat)) { "TypeEncodedName needs `word` or `word=qualified.Type`, not `$entry`." }
    val type = FqName(entry.substringAfter('=', ""))
    return Affix(wordsOf(entry.substringBefore('='))) { type.isRoot || isOrExtends(it, type) }
}

private fun KaSession.isOrExtends(type: KaType, name: FqName): Boolean {
    val names = classNames(name)
    return (sequenceOf(type) + type.allSupertypes).any { (it as? KaClassType)?.classId?.asSingleFqName() in names }
}
