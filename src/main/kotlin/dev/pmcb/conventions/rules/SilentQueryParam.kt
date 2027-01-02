package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.psi.KtArrayAccessExpression
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtSafeQualifiedExpression

class SilentQueryParam(config: Config) : Rule(config, "An optional query parameter is parsed through a query parser.") {
    private val queryParserFunction: String by config("")
    private val queryParserFunctions: List<String> by config(emptyList())
    private var names: Set<String> = emptySet()

    override fun visitKtFile(file: KtFile) {
        names = qualifiedNames("SilentQueryParam", "queryParserFunction", queryParserFunction, queryParserFunctions)
        super.visitKtFile(file)
    }

    override fun visitSafeQualifiedExpression(expression: KtSafeQualifiedExpression) {
        super.visitSafeQualifiedExpression(expression)
        val parameters = (expression.receiverExpression as? KtArrayAccessExpression)?.arrayExpression ?: return
        if (parameters.text.substringAfterLast('.') != "queryParameters" || expression.selectorExpression !is KtCallExpression) return
        val message = "a malformed query parameter can read as an absent one here; use ${names.joinToString(" or ")}"
        report(Finding(Entity.from(expression), message))
    }
}
