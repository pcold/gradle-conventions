package conventions.rules

import dev.detekt.api.Config
import dev.detekt.api.Entity
import dev.detekt.api.Finding
import dev.detekt.api.RequiresAnalysisApi
import dev.detekt.api.Rule
import dev.detekt.api.config
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.analyze
import org.jetbrains.kotlin.analysis.api.symbols.KaNamedClassSymbol
import org.jetbrains.kotlin.analysis.api.symbols.KaSymbolModality
import org.jetbrains.kotlin.analysis.api.types.KaClassType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.psi.KtFile
import org.jetbrains.kotlin.psi.KtNamedFunction
import org.jetbrains.kotlin.psi.KtTypeReference

class SealedResultError(config: Config) :
    Rule(config, "The error type of a result is a sealed hierarchy."),
    RequiresAnalysisApi {
    private val resultType: String by config("")
    private val resultTypes: List<String> by config(emptyList())
    private var names: Set<String> = emptySet()

    override fun visitKtFile(file: KtFile) {
        names = qualifiedNames("SealedResultError", "resultType", resultType, resultTypes)
        super.visitKtFile(file)
    }

    override fun visitTypeReference(typeReference: KtTypeReference) {
        super.visitTypeReference(typeReference)
        val message = analyze(typeReference) { unsealedError(typeReference.type) } ?: return
        report(Finding(Entity.from(typeReference), message))
    }

    override fun visitNamedFunction(function: KtNamedFunction) {
        super.visitNamedFunction(function)
        val message = analyze(function) {
            val returned = function.symbol.returnType
            when {
                (normalized(returned) as? KaClassType)?.classId?.asFqNameString() == "kotlin.Result" ->
                    "kotlin.Result has no typed error; return ${names.joinToString(" or ")}"
                function.hasDeclaredReturnType() -> null
                else -> unsealedError(returned)
            }
        } ?: return
        report(Finding(Entity.atName(function), message))
    }

    private fun KaSession.unsealedError(type: KaType): String? {
        val result = normalized(type) as? KaClassType ?: return null
        if (result.classId.asFqNameString() !in names) return null
        val error = normalized(result.typeArguments.lastOrNull()?.type ?: return null)
        val symbol = (error as? KaClassType)?.symbol as? KaNamedClassSymbol ?: return null
        if (error.isNothingType || symbol.modality == KaSymbolModality.SEALED || isSealedLeaf(symbol, error)) return null
        return "`${symbol.name.asString()}` is not a sealed error hierarchy; use one, so that a `when` over the error is exhaustive"
    }

    private fun KaSession.isSealedLeaf(symbol: KaNamedClassSymbol, type: KaType): Boolean =
        symbol.modality == KaSymbolModality.FINAL &&
            type.allSupertypes.any { ((it as? KaClassType)?.symbol as? KaNamedClassSymbol)?.modality == KaSymbolModality.SEALED }
}
