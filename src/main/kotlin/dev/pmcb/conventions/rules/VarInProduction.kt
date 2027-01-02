package dev.pmcb.conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtDeclaration
import org.jetbrains.kotlin.psi.KtDestructuringDeclaration
import org.jetbrains.kotlin.psi.KtParameter
import org.jetbrains.kotlin.psi.KtProperty

class VarInProduction(config: Config) : Rule(config, "Production code declares a `val`, or says why a value is reassigned.") {
    override fun visitDeclaration(dcl: KtDeclaration) {
        super.visitDeclaration(dcl)
        val mutable = when (dcl) {
            is KtProperty -> dcl.isVar
            is KtParameter -> dcl.isMutable
            is KtDestructuringDeclaration -> dcl.isVar
            else -> false
        }
        if (mutable) report(Finding(Entity.from(dcl), "`var` in production code; use a `val`, or suppress this rule with a reason"))
    }
}
