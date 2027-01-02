package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtDeclarationWithBody
import org.jetbrains.kotlin.psi.KtFunctionLiteral
import org.jetbrains.kotlin.psi.KtReturnExpression
import org.jetbrains.kotlin.psi.psiUtil.getStrictParentOfType

class NonLocalReturn(config: Config) :
    Rule(config, "An unlabeled `return` inside a lambda leaves the enclosing function, not the lambda.") {
    override fun visitReturnExpression(expression: KtReturnExpression) {
        super.visitReturnExpression(expression)
        if (expression.getTargetLabel() != null) return
        val lambda = expression.getStrictParentOfType<KtDeclarationWithBody>() as? KtFunctionLiteral ?: return
        if (lambda.bodyExpression?.statements?.singleOrNull() === expression) return
        val message = "this `return` leaves the enclosing function from inside a lambda; use `return@label`, or return outside the lambda"
        report(Finding(Entity.from(expression), message))
    }
}
