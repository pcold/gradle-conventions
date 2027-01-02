package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.psi.KtDestructuringDeclarationEntry
import org.jetbrains.kotlin.psi.KtNamedDeclaration
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty

class MoneyAsBinaryFloat(config: Config) :
    Rule(config, "Money is a decimal, never a binary floating-point number."),
    RequiresAnalysisApi {
    private val moneyTokens: Set<String> by config(defaultMoneyTokens, ::tokens)
    private val additionalMoneyTokens: Set<String> by config(emptyList(), ::tokens)

    override fun visitNamedDeclaration(declaration: KtNamedDeclaration) {
        super.visitNamedDeclaration(declaration)
        when (declaration) {
            is KtProperty, is KtParameter, is KtNamedFunction, is KtDestructuringDeclarationEntry -> Unit
            else -> return
        }
        val name = declaration.name ?: return
        if (wordsOf(name).none { it in moneyTokens || it in additionalMoneyTokens }) return
        val type = analyze(declaration) { (normalized(declaration.returnType) as? KaClassType)?.classId?.asFqNameString() }
        if (type != "kotlin.Double" && type != "kotlin.Float") return
        report(Finding(Entity.atName(declaration), "`$name` is ${type.removePrefix("kotlin.")}; store money as BigDecimal"))
    }
}

private val defaultMoneyTokens: List<String> =
    MoneyAsBinaryFloat::class.java.getResource("/conventions/money-tokens.txt")!!.readText().lines().filter(String::isNotBlank)

private val wordBoundary = Regex("""[^\p{L}]+|(?<=\p{Ll})(?=\p{Lu})|(?<=\p{Lu})(?=\p{Lu}\p{Ll})""")

private fun wordsOf(name: String): List<String> = name.split(wordBoundary).filter(String::isNotEmpty).map(String::lowercase)

private fun tokens(entries: List<String>): Set<String> = entries.onEach {
    require(wordsOf(it) == listOf(it)) { "MoneyAsBinaryFloat needs single lowercase words as money tokens, not `$it`." }
}.toSet()
