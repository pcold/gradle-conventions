package conventions.rules

import org.jetbrains.kotlin.analysis.api.KaExperimentalApi
import org.jetbrains.kotlin.analysis.api.KaSession
import org.jetbrains.kotlin.analysis.api.types.KaDefinitelyNotNullType
import org.jetbrains.kotlin.analysis.api.types.KaFlexibleType
import org.jetbrains.kotlin.analysis.api.types.KaType
import org.jetbrains.kotlin.psi.KtCallExpression

@OptIn(KaExperimentalApi::class)
internal fun KaSession.resolvedCallableName(expression: KtCallExpression): String? =
    expression.resolveSymbol()?.callableId?.asSingleFqName()?.asString()

internal fun KaSession.normalized(type: KaType): KaType =
    when (val expanded = type.fullyExpandedType) {
        is KaFlexibleType -> expanded.lowerBound
        is KaDefinitelyNotNullType -> expanded.original
        else -> expanded
    }
