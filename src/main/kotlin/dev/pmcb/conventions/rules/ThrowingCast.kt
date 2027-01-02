package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.lexer.KtTokens
import org.jetbrains.kotlin.psi.KtBinaryExpressionWithTypeRHS

class ThrowingCast(config: Config) : Rule(config, "A cast uses `as?` and handles the null.") {
    override fun visitBinaryWithTypeRHSExpression(expression: KtBinaryExpressionWithTypeRHS) {
        super.visitBinaryWithTypeRHSExpression(expression)
        if (expression.operationReference.getReferencedNameElementType() != KtTokens.AS_KEYWORD) return
        report(Finding(Entity.from(expression), "`as` throws on a mismatch; use `as?` and handle the null, or avoid the cast"))
    }
}
