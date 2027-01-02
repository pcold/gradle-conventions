package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaPackageSymbol
import org.jetbrains.kotlin.idea.references.mainReference
import org.jetbrains.kotlin.name.FqName
import org.jetbrains.kotlin.psi.KtCallExpression
import org.jetbrains.kotlin.psi.KtDotQualifiedExpression
import org.jetbrains.kotlin.psi.KtElement
import org.jetbrains.kotlin.psi.KtExpression
import org.jetbrains.kotlin.psi.KtImportDirective
import org.jetbrains.kotlin.psi.KtPackageDirective
import org.jetbrains.kotlin.psi.KtSimpleNameExpression
import org.jetbrains.kotlin.psi.KtUserType

class FullyQualifiedReference(config: Config) :
    Rule(config, "A type, function or property is referenced by its short name, through an import."),
    RequiresAnalysisApi {
    private val allowedReferences: Set<String> by config(emptyList<String>()) { it.toSet() }

    override fun visitImportDirective(importDirective: KtImportDirective): Unit = Unit

    override fun visitPackageDirective(directive: KtPackageDirective): Unit = Unit

    override fun visitDotQualifiedExpression(expression: KtDotQualifiedExpression) {
        super.visitDotQualifiedExpression(expression)
        reportPackageQualifier(expression, expression.receiverExpression.lastName(), expression.lastName())
    }

    override fun visitUserType(type: KtUserType) {
        super.visitUserType(type)
        reportPackageQualifier(type, type.qualifier?.referenceExpression, type.referenceExpression)
    }

    private fun reportPackageQualifier(reference: KtElement, qualifier: KtSimpleNameExpression?, target: KtSimpleNameExpression?) {
        if (qualifier == null || target == null) return
        val packageName = analyze(reference) { if (packageNamed(target) == null) packageNamed(qualifier) else null } ?: return
        val name = target.getReferencedNameAsName()
        if (packageName.child(name).asString() in allowedReferences) return
        val message = "`$name` is written with its package; import it, with `import … as` where two short names collide"
        report(Finding(Entity.from(reference), message))
    }

    private fun KtExpression.lastName(): KtSimpleNameExpression? = when (this) {
        is KtDotQualifiedExpression -> selectorExpression?.lastName()
        is KtCallExpression -> calleeExpression as? KtSimpleNameExpression
        else -> this as? KtSimpleNameExpression
    }

    private fun KaSession.packageNamed(name: KtSimpleNameExpression): FqName? =
        (name.mainReference.resolveToSymbol() as? KaPackageSymbol)?.fqName
}
